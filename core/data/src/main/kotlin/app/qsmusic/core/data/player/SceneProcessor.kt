package app.qsmusic.core.data.player

import app.qsmusic.core.model.SoundPreset
import app.qsmusic.core.model.SoundScene
import app.qsmusic.core.model.SoundScenes
import kotlin.math.exp

/** Immutable block controls. Audio history belongs to each renderer, never to the shared settings. */
internal object SceneControls {
    private val dry = SoundScenes()
    @Volatile private var current = dry
    var scenes: SoundScenes
        get() = current.let { if (it.trackKey == trackKey) it else dry }
        set(value) { current = value }
    @Volatile var trackKey: String? = null
}

/** Zero lookahead. Fade through dry when changing algorithms, never when adjusting the amount.
 * Each channel advances independently. Delay storage is allocated only for enabled time effects.
 */
internal class SceneProcessor(private val rate: Int, private val channels: Int) {
    private var lanes: Array<Lane>? = null
    private var key: String? = null
    private var preset = SoundPreset.Room
    private var requested = preset
    private var amount = 0f
    // The scene already mixes its own dry signal. Fade the output limiter at bypass.
    val blend: Float get() = (amount * 100f).coerceAtMost(1f)
    private var target = 0f
    private val step = 1f / (rate * 0.028f)

    fun reset() {
        amount = 0f
        lanes?.forEach { it.clear() }
    }

    fun prepare(scene: SoundScene, trackKey: String? = SceneControls.trackKey): Boolean {
        if (key != trackKey) {
            key = trackKey
            reset()
        }
        target = if (scene.enabled) scene.amount.coerceIn(0, 100) * .01f else 0f
        if (target == 0f && amount == 0f) return false
        requested = scene.preset
        if (amount == 0f) preset = requested
        val bank = lanes ?: Array(channels) { Lane(rate, it) }.also { lanes = it }
        if (target > 0f) bank.forEach { it.reserve(requested) }
        return true
    }

    fun sample(ch: Int, dry: Float): Float {
        if (ch == 0) {
            val goal = if (requested == preset) target else 0f
            if (amount > goal) {
                amount = maxOf(goal, amount - step)
                if (amount == 0f) {
                    lanes?.forEach { it.clear() }
                    preset = requested
                }
            } else if (amount < goal) amount = minOf(goal, amount + step)
        }
        if (amount == 0f) return dry
        val lane = lanes!![ch]
        val x = if (dry.isFinite()) dry.coerceIn(-4f, 4f) else 0f
        return x + amount * (lane.process(x, preset) - x)
    }

    private class Lane(val rate: Int, val channel: Int) {
        private var network: Array<Delay>? = null
        private var echo: Delay? = null
        private var low = 0f
        private var mid = 0f
        private val lowCut = (1.0 - exp(-2.0 * Math.PI * 330 / rate)).toFloat()
        private val highCut = (1.0 - exp(-2.0 * Math.PI * 3200 / rate)).toFloat()
        private val damping = (1.0 - exp(-2.0 * Math.PI * 5100 / rate)).toFloat()

        fun reserve(preset: SoundPreset) {
            when (preset) {
                SoundPreset.Echo -> if (echo == null) echo = Delay(rate * (if (channel % 2 == 0) 239 else 311) / 1000)
                SoundPreset.Room, SoundPreset.Hall, SoundPreset.Air -> if (network == null) {
                    val lengths = intArrayOf(1423, 1789, 1999, 2371)
                    network = Array(4) { i -> Delay(((lengths[i] + (channel % 2) * (17 + i * 26)) * rate / 48000) or 1) }
                }
                else -> Unit
            }
        }

        fun clear() {
            low = 0f
            mid = 0f
            network?.forEach { it.clear() }
            echo?.clear()
        }

        fun process(x: Float, preset: SoundPreset): Float {
            low += lowCut * (x - low)
            mid += highCut * (x - mid)
            return when (preset) {
                SoundPreset.Warm -> .70f * x + .20f * mid + .42f * low
                SoundPreset.Clear -> .96f * x + .39f * (x - mid) - .23f * low
                SoundPreset.Echo -> {
                    val tap = echo!!
                    val repeat = tap.read(damping)
                    tap.write(x + repeat * .39f)
                    .80f * x + .50f * repeat
                }
                else -> {
                    // Four decorrelated lines. The normalized Hadamard feedback matrix is
                    // orthogonal, with a lossy low-pass and a loop gain strictly below one.
                    val delay = network!!
                    val a = delay[0].read(damping)
                    val b = delay[1].read(damping)
                    val c = delay[2].read(damping)
                    val d = delay[3].read(damping)
                    val air = preset == SoundPreset.Air
                    val drive = (x - (if (air) .95f else .38f) * low) * .5f
                    val k = if (air) .441f else if (preset == SoundPreset.Hall) .395f else .245f
                    delay[0].write(drive + k * (a + b + c + d))
                    delay[1].write(drive + k * (a - b + c - d))
                    delay[2].write(drive + k * (a + b - c - d))
                    delay[3].write(drive + k * (a - b - c + d))
                    val field = .5f * (a - b - c + d)
                    when (preset) {
                        SoundPreset.Room -> .91f * x + .44f * field
                        SoundPreset.Hall -> .79f * x + .68f * field
                        else -> .71f * x + .08f * (x - mid) + .66f * field
                    }
                }
            }
        }
    }

    /** Logical clear in O(1), including during mid-buffer preset changes. */
    private class Delay(length: Int) {
        private val buffer = FloatArray(length.coerceAtLeast(1))
        private var pos = 0
        private var filled = false
        private var last = 0f
        fun clear() {
            pos = 0
            filled = false
            last = 0f
        }
        fun read(alpha: Float): Float {
            if (!filled) return 0f
            last += alpha * (buffer[pos] - last)
            return last
        }
        fun write(value: Float) {
            buffer[pos++] = value
            if (pos == buffer.size) {
                pos = 0
                filled = true
            }
        }
    }
}

/** Apply effects only to the two separated signals. Maintain the existing gain and clip stage. */
internal class StemScenes(rate: Int, channels: Int) {
    private val voice = SceneProcessor(rate, channels)
    private val music = SceneProcessor(rate, channels)
    private var onVoice = false
    private var onMusic = false

    fun reset() {
        voice.reset()
        music.reset()
    }
    fun prepare(scenes: SoundScenes): Boolean {
        val key = SceneControls.trackKey
        onVoice = voice.prepare(scenes.vocal, key)
        onMusic = music.prepare(scenes.backing, key)
        return onVoice || onMusic
    }
    fun mix(ch: Int, original: Float, stem: Float, vocalGain: Float, backingGain: Float): Float {
        val vocal = if (onVoice) voice.sample(ch, stem) else stem
        val residual = original - stem
        val backing = if (onMusic) music.sample(ch, residual) else residual
        return vocalGain * vocal + backingGain * backing
    }
}
