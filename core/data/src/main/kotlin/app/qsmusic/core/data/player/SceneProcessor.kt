package app.qsmusic.core.data.player

import app.qsmusic.core.model.MixPreset
import app.qsmusic.core.model.SoundPreset
import app.qsmusic.core.model.SoundScene
import app.qsmusic.core.model.SoundScenes
import kotlin.math.exp
import kotlin.math.abs
import app.qsmusic.core.model.SceneComparison

/** Immutable block controls. Audio history belongs to each renderer, never to the shared settings. */
internal object SceneControls {
    private val dry = SoundScenes()
    @Volatile private var current = dry
    var scenes: SoundScenes
        get() = current.let { if (it.trackKey == trackKey) it else dry }
        set(value) { current = value }
    @Volatile var trackKey: String? = null
        set(value) {
            if (field != value) SceneComparison.clear()
            field = value
        }
}

/** Zero lookahead. Fade through dry when changing algorithms, never when adjusting the amount.
 * Each channel advances independently. Delay storage is allocated only for enabled time effects.
 */
internal class SceneProcessor(private val rate: Int, private val channels: Int) {
    private var lanes: Array<Lane>? = null
    private var key: String? = null
    private var preset = SoundPreset.Room
    private var requested = preset
    private var recipe: MixPreset? = null
    private var nextRecipe: MixPreset? = null
    private val dynamics = LinkedDynamics(rate)
    private var amount = 0f
    // The scene already mixes its own dry signal. Fade the output limiter at bypass.
    private var compare = false
    private var audible = 1f
    val blend: Float get() = (amount * 100f).coerceAtMost(1f) * audible
    private var target = 0f
    private val step = 1f / (rate * 0.028f)

    fun reset() {
        amount = 0f
        dynamics.reset()
        lanes?.forEach { it.clear() }
    }

    fun prepare(scene: SoundScene, trackKey: String? = SceneControls.trackKey, program: MixPreset? = null): Boolean {
        if (key != trackKey) {
            key = trackKey
            reset()
        }
        compare = SceneComparison.active(trackKey)
        if (amount == 0f) audible = if (compare) 0f else 1f
        target = if (scene.enabled) scene.amount.coerceIn(0, 100) * .01f else 0f
        if (target == 0f && amount == 0f) {
            lanes = null
            return false
        }
        requested = scene.preset
        nextRecipe = program
        if (amount == 0f) {
            preset = requested
            recipe = nextRecipe
        }
        val bank = lanes ?: Array(channels) { Lane(rate, it) }.also { lanes = it }
        if (target > 0f) {
            val storage = when (program) {
                MixPreset.ShortVideo, MixPreset.Slowed -> SoundPreset.Hall
                MixPreset.SpedUp, MixPreset.DeepBass -> null
                null -> requested
            }
            if (storage != null) bank.forEach { it.reserve(storage) }
        }
        return true
    }

    fun sample(ch: Int, dry: Float): Float {
        if (ch == 0) {
            audible = if (compare) maxOf(0f, audible - step) else minOf(1f, audible + step)
            val goal = if (requested == preset && recipe == nextRecipe) target else 0f
            if (amount > goal) {
                amount = maxOf(goal, amount - step)
                if (amount == 0f) {
                    lanes?.forEach { it.clear() }
                    dynamics.reset()
                    recipe = nextRecipe
                    preset = requested
                }
            } else if (amount < goal) amount = minOf(goal, amount + step)
        }
        if (amount == 0f) return dry
        val lane = lanes!![ch]
        val x = if (dry.isFinite()) dry.coerceIn(-4f, 4f) else 0f
        val program = recipe
        if (program != null) {
            val shaped = lane.combine(x, program)
            val gain = dynamics.gain(shaped, ch, channels, program)
            return x + audible * amount * (shaped * gain - x)
        }
        val wet = lane.process(x, preset, amount)
        val mix = if (preset == SoundPreset.Room || preset == SoundPreset.Hall || preset == SoundPreset.Air ||
            preset == SoundPreset.Echo || preset == SoundPreset.Warm || preset == SoundPreset.Clear)
            minOf(1f, amount * 2f) else amount
        return x + audible * mix * (wet - x)
    }

    // Link channels using the preceding complete frame, without looking ahead.
    private class LinkedDynamics(rate: Int) {
        private val attack = (1 - exp(-1.0 / (.008 * rate))).toFloat()
        private val release = (1 - exp(-1.0 / (.19 * rate))).toFloat()
        private var peak = 0f
        private var envelope = 0f
        private var level = 1f
        fun reset() { peak = 0f; envelope = 0f; level = 1f }
        fun gain(x: Float, channel: Int, channels: Int, program: MixPreset): Float {
            if (program == MixPreset.Slowed) return 1f
            val result = level
            peak = maxOf(peak, abs(x))
            if (channel == channels - 1) {
                envelope += (peak - envelope) * if (peak > envelope) attack else release
                val knee = if (program == MixPreset.ShortVideo) .19f else .28f
                val over = (envelope - knee).coerceAtLeast(0f)
                val reduction = if (program == MixPreset.SpedUp) .28f else .50f
                level = 1f - reduction * over / (knee + over)
                peak = 0f
            }
            return result
        }
    }

    private class Lane(val rate: Int, val channel: Int) {
        private var network: Array<Delay>? = null
        private var echo: Delay? = null
        private var low = 0f
        private var mid = 0f
        private val lowCut = (1.0 - exp(-2.0 * Math.PI * 330 / rate)).toFloat()
        private val highCut = (1.0 - exp(-2.0 * Math.PI * 3200 / rate)).toFloat()
        private val damping = (1.0 - exp(-2.0 * Math.PI * 5100 / rate)).toFloat()

        private var bass = 0f
        private var body = 0f
        private val bassCut = (1.0 - exp(-2.0 * Math.PI * 115 / rate)).toFloat()
        private val bodyCut = (1.0 - exp(-2.0 * Math.PI * 1100 / rate)).toFloat()
        private var motion: ModulatedDelay? = null
        private var held = 0f
        private var countdown = 0

        fun reserve(preset: SoundPreset) {
            when (preset) {
                SoundPreset.Echo -> if (echo == null) echo = Delay(rate * (if (channel % 2 == 0) 239 else 311) / 1000)
                SoundPreset.Chorus, SoundPreset.Surround, SoundPreset.Tape ->
                    if (motion == null) motion = ModulatedDelay(rate, channel)
                SoundPreset.Room, SoundPreset.Hall, SoundPreset.Air, SoundPreset.Live -> if (network == null) {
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
            motion?.clear()
            bass = 0f
            body = 0f
            held = 0f
            countdown = 0
        }

        fun combine(x: Float, program: MixPreset): Float {
            filter(x)
            val presence = mid - body
            return when (program) {
                MixPreset.ShortVideo -> {
                    val contour = x + .54f * bass - .35f * (body - bass) + .35f * presence + .23f * (x - mid)
                    val excited = contour * 1.21f / (1f + .23f * abs(contour))
                    excited + .32f * (reverb(x, SoundPreset.Room, 0f, 0f) - .91f * x)
                }
                MixPreset.Slowed -> .14f * x + .22f * mid + .17f * low +
                    .86f * reverb(x, SoundPreset.Hall, .95f, 1f)
                MixPreset.SpedUp -> 1.08f * x + .52f * bass + .12f * presence
                MixPreset.DeepBass -> {
                    val sub = 3.4f * bass
                    val driven = sub / (1f + abs(sub))
                    .86f * x - .24f * (body - bass) + .88f * bass + .63f * driven
                }
            }
        }

        private fun filter(x: Float) {
            bass += bassCut * (x - bass)
            body += bodyCut * (x - body)
            low += lowCut * (x - low)
            mid += highCut * (x - mid)
        }

        fun process(x: Float, preset: SoundPreset, amount: Float): Float {
            val boost = (2f * amount - 1f).coerceAtLeast(0f)
            filter(x)
            return when (preset) {
                SoundPreset.Bass -> .78f * x + 1.57f * bass
                SoundPreset.Presence -> .62f * x + .91f * (mid - low) + .30f * (x - body)
                SoundPreset.Close -> {
                    val v = x - .68f * bass + .42f * (mid - body)
                    1.85f * v / (1f + 1.55f * abs(v))
                }
                SoundPreset.Soft -> .12f * x + .53f * mid + .49f * body
                SoundPreset.Surround -> {
                    val reflection = motion!!.tap(x - low, 8f + (channel % 2) * 9f, 0f, 0f)
                    .82f * x + (if (channel % 2 == 0) .55f else -.55f) * reflection
                }
                SoundPreset.Chorus -> .69f * x + .58f * motion!!.tap(x, 21f, 3.7f, .69f)
                SoundPreset.Vinyl -> {
                    val v = .70f * mid + .25f * body + .33f * low - .21f * bass
                    1.45f * v / (1f + .98f * abs(v))
                }
                SoundPreset.Tape -> {
                    val v = motion!!.tap(.44f * x + .56f * mid, 3.5f, 1.35f, 1.55f)
                    .21f * x + 1.36f * v / (1f + 1.28f * abs(v))
                }
                SoundPreset.LoFi -> {
                    if (countdown-- <= 0) {
                        countdown = (rate / 9500 - 1).coerceAtLeast(0)
                        held = kotlin.math.round((mid - .75f * low) * 96f) / 96f
                    }
                    .2f * x + .96f * held
                }
                SoundPreset.Warm -> (.70f - .45f * boost) * x + (.20f + .19f * boost) * mid + (.42f + .56f * boost) * low
                SoundPreset.Clear -> (.96f - .10f * boost) * x + (.39f + .79f * boost) * (x - mid) - (.23f + .26f * boost) * low
                SoundPreset.Echo -> {
                    val tap = echo!!
                    val repeat = tap.read(damping)
                    tap.write(x + repeat * (.39f + .21f * boost))
                    (.80f - .32f * boost) * x + (.50f + .28f * boost) * repeat
                }
                else -> reverb(x, preset, boost, amount)
            }
        }

        private fun reverb(x: Float, preset: SoundPreset, boost: Float, amount: Float): Float {
            // Four decorrelated lines. The normalized Hadamard feedback matrix is
            // orthogonal, with a lossy low-pass and a loop gain strictly below one.
            val delay = network!!
            val a = delay[0].read(damping)
            val b = delay[1].read(damping)
            val c = delay[2].read(damping)
            val d = delay[3].read(damping)
            val air = preset == SoundPreset.Air
            val drive = (x - (if (air) .95f else .38f) * low) * .5f
            val k = when (preset) {
                SoundPreset.Live -> .26f + .09f * amount
                SoundPreset.Air -> .441f + .023f * boost
                SoundPreset.Hall -> .395f + .056f * boost
                else -> .245f + .115f * boost
            }
            delay[0].write(drive + k * (a + b + c + d))
            delay[1].write(drive + k * (a - b + c - d))
            delay[2].write(drive + k * (a + b - c - d))
            delay[3].write(drive + k * (a - b - c + d))
            val field = .5f * (a - b - c + d)
            return when (preset) {
                SoundPreset.Room -> (.91f - .31f * boost) * x + (.44f + .60f * boost) * field
                SoundPreset.Hall -> (.79f - .40f * boost) * x + (.68f + .39f * boost) * field
                SoundPreset.Live -> .77f * x + .21f * (mid - low) + .58f * a + .52f * c - .34f * b
                else -> (.71f - .42f * boost) * x + .08f * (x - mid) + (.66f + .34f * boost) * field
            }
        }
    }

    // Fractional delay with a smooth, channel-offset oscillator. No lookahead or per-frame allocation.
    private class ModulatedDelay(val rate: Int, val channel: Int) {
        private val data = FloatArray(rate / 30 + 4)
        private var pos = 0
        private var valid = 0
        private var phase = 0f
        private fun read(age: Int): Float {
            if (age > valid) return 0f
            val i = pos - age
            return data[if (i < 0) i + data.size else i]
        }
        fun clear() { pos = 0; valid = 0; phase = 0f }
        fun tap(input: Float, ms: Float, depth: Float, hz: Float): Float {
            phase += hz / rate
            if (phase >= 1f) phase -= 1f
            val p = 2f * phase - 1f
            val wave = 4f * p * (1f - abs(p)) * (if (channel % 2 == 0) 1f else -1f)
            val delay = ((ms + depth * wave) * rate * .001f).coerceAtLeast(1f)
            val age = delay.toInt()
            val first = read(age)
            val result = first + (delay - age) * (read(age + 1) - first)
            data[pos++] = input
            if (pos == data.size) pos = 0
            if (valid < data.size) valid++
            return result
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
