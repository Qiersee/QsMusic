package app.qsmusic.core.model

enum class SoundTarget { Mix, Vocal, Backing }
enum class SoundPreset { Room, Hall, Air, Echo, Warm, Clear, Bass, Presence, Close, Soft, Surround, Chorus, Live, Vinyl, Tape, LoFi }

enum class MixPreset(val rate: Float = 1f) {
    ShortVideo, Slowed(.88f), SpedUp(1.12f), DeepBass;

    fun supports(key: String?) = rate == 1f || key == null ||
        key.substringBefore(':').lowercase() in nativeSources

    private companion object {
        val nativeSources = setOf("local", "netease", "kugou", "qq", "qishui", "bilibili")
    }
}

/** A temporary playback comparison. Never part of a saved scene or the separation policy. */
class SceneComparison(private val track: String?) {
    fun start() { current.value = this }
    fun stop() { current.compareAndSet(this, null) }

    companion object {
        private val current = kotlinx.coroutines.flow.MutableStateFlow<SceneComparison?>(null)
        val changes: kotlinx.coroutines.flow.StateFlow<SceneComparison?> get() = current
        fun active(key: String?): Boolean = current.value?.let { it.track == key } == true
        fun clear() { current.value = null }
    }
}

/** Each bus remembers its own bypass, preset and wet amount across tracks and restarts. */
data class SoundScene(
    val preset: SoundPreset = SoundPreset.Room,
    val amount: Int = 35,
    val enabled: Boolean = false,
) {
    val active get() = enabled && amount > 0
    internal fun encode() = "${preset.name}:${amount.coerceIn(0, 100)}:${if (enabled) 1 else 0}"
}

enum class SceneScope { Global, Track }

data class SoundScenes(
    val mix: SoundScene = SoundScene(),
    val vocal: SoundScene = SoundScene(),
    val backing: SoundScene = SoundScene(),
    val bypass: Boolean = !(mix.enabled || vocal.enabled || backing.enabled),
    // Playback context is never serialized with the three buses.
    val trackKey: String? = null,
    val scope: SceneScope = SceneScope.Global,
    val rememberTrack: Boolean = false,
    val combined: Boolean = false,
    val recipe: MixPreset = MixPreset.ShortVideo,
    val strength: Int = 65,
    // null follows the selected recipe, including old saved songs.
    val speedPercent: Int? = null,
    val pitchFollowsSpeed: Boolean = true,
) {
    val enabled get() = !bypass
    val hasStems get() = enabled && !combined && (vocal.active || backing.active)
    fun master(on: Boolean) = copy(bypass = !on)
    val activeMix get() = enabled && if (combined) strength > 0 && recipe.supports(trackKey) else mix.active
    val speedSupported get() = MixPreset.Slowed.supports(trackKey)
    val speed get() = speedPercent?.coerceIn(50, 200)?.div(100f)
        ?: if (combined && strength > 0) recipe.rate else 1f
    fun rateFor(key: String?, comparing: Boolean): Float =
        if (enabled && key != null && key == trackKey && speedSupported && !comparing) speed else 1f
    fun pitchFor(rate: Float) = if (pitchFollowsSpeed) rate else 1f
    val speedActive get() = rateFor(trackKey, false) != 1f

    fun forPlayback(): SoundScenes = when {
        bypass -> SoundScenes(trackKey = trackKey)
        !combined -> this
        !activeMix -> SoundScenes(trackKey = trackKey, bypass = !speedActive, speedPercent = speedPercent, pitchFollowsSpeed = pitchFollowsSpeed)
        else -> copy(mix = SoundScene(SoundPreset.Room, strength, true),
            vocal = SoundScene(), backing = SoundScene())
    }
    operator fun get(bus: SoundTarget) = when (bus) {
        SoundTarget.Mix -> mix
        SoundTarget.Vocal -> vocal
        SoundTarget.Backing -> backing
    }
    fun with(bus: SoundTarget, scene: SoundScene) = when (bus) {
        SoundTarget.Mix -> copy(mix = scene)
        SoundTarget.Vocal -> copy(vocal = scene)
        SoundTarget.Backing -> copy(backing = scene)
    }
    fun encode() = listOf(mix, vocal, backing).joinToString("|") { it.encode() } + (if (bypass) "|off" else "|on") +
        "|v2|" + recipe.name + "|" + strength.coerceIn(0, 100) + (if (combined) "|1" else "|0") +
        "|" + (speedPercent?.coerceIn(50, 200)?.toString() ?: "") + if (pitchFollowsSpeed) "|1" else "|0"

    companion object {
        fun decode(raw: String?): SoundScenes {
            val parts = raw?.split('|') ?: return SoundScenes()
            fun parse(index: Int): SoundScene {
                val values = parts.getOrNull(index)?.split(':') ?: return SoundScene()
                if (values.size != 3) return SoundScene()
                val preset = SoundPreset.entries.find { it.name == values[0] } ?: return SoundScene()
                val amount = values[1].toIntOrNull()?.takeIf { it in 0..100 } ?: return SoundScene()
                return SoundScene(preset, if (parts.getOrNull(4) == "v2") amount else (amount + 1) / 2, values[2] == "1")
            }
            val recipe = MixPreset.entries.find { it.name == parts.getOrNull(5) }
            val strength = parts.getOrNull(6)?.toIntOrNull()?.takeIf { it in 0..100 }
            val combined = parts.getOrNull(7) == "1"
            val buses = SoundScenes(parse(0), parse(1), parse(2), combined = combined,
                recipe = recipe ?: MixPreset.ShortVideo, strength = strength ?: 65,
                speedPercent = parts.getOrNull(8)?.toIntOrNull()?.takeIf { it in 50..200 },
                pitchFollowsSpeed = parts.getOrNull(9) != "0")
            if (combined && (recipe == null || strength == null)) return buses.master(false)
            return when (parts.getOrNull(3)) {
                null -> buses // Legacy records inferred power from the three buses.
                "on" -> buses.master(true)
                else -> buses.master(false)
            }
        }
    }
}
