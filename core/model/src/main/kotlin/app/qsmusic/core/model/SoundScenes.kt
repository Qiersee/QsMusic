package app.qsmusic.core.model

enum class SoundTarget { Mix, Vocal, Backing }
enum class SoundPreset { Room, Hall, Air, Echo, Warm, Clear }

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
) {
    val enabled get() = !bypass
    val hasStems get() = enabled && (vocal.active || backing.active)
    fun master(on: Boolean) = copy(bypass = !on)
    fun forPlayback() = if (bypass) SoundScenes(trackKey = trackKey) else this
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
    fun encode() = listOf(mix, vocal, backing).joinToString("|") { it.encode() } + if (bypass) "|off" else "|on"

    companion object {
        fun decode(raw: String?): SoundScenes {
            val parts = raw?.split('|') ?: return SoundScenes()
            fun parse(index: Int): SoundScene {
                val values = parts.getOrNull(index)?.split(':') ?: return SoundScene()
                if (values.size != 3) return SoundScene()
                val preset = SoundPreset.entries.find { it.name == values[0] } ?: return SoundScene()
                val amount = values[1].toIntOrNull()?.takeIf { it in 0..100 } ?: return SoundScene()
                return SoundScene(preset, amount, values[2] == "1")
            }
            val buses = SoundScenes(parse(0), parse(1), parse(2))
            return when (parts.getOrNull(3)) {
                null -> buses // Legacy records inferred power from the three buses.
                "on" -> buses.master(true)
                else -> buses.master(false)
            }
        }
    }
}
