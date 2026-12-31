package app.qsmusic.core.data.offline

import app.qsmusic.core.model.AudioQuality

/** A complete legacy copy is playable and removable even if its tier is unknown. */
data class CachedAudio(val quality: AudioQuality?)

internal data class AudioCopy(val key: String, val tier: AudioQuality?)

internal fun audioSlot(track: String, tier: AudioQuality?): String =
    "$track@${tier?.name ?: "Unknown"}.v2"

// Old keys recorded the request instead of the reply. Do not trust them as tiers.
internal fun audioSlots(track: String): Sequence<AudioCopy> = sequence {
    for (tier in AudioQuality.entries.asReversed() + null) {
        val key = audioSlot(track, tier)
        yield(AudioCopy(fillResource(key), tier))
        yield(AudioCopy(key, tier))
    }
    for (tier in AudioQuality.entries.asReversed()) {
        val key = "$track@${tier.name}"
        yield(AudioCopy(fillResource(key), null))
        yield(AudioCopy(key, null))
    }
}

internal fun AudioCopy.satisfies(want: AudioQuality, manual: Boolean): Boolean =
    tier != null && (tier == want || !manual && tier > want)

internal fun List<AudioCopy>.preferredCopy(want: AudioQuality, manual: Boolean, offline: Boolean): AudioCopy? =
    if (offline) firstOrNull() else firstOrNull { it.satisfies(want, manual) }

internal fun betterCopy(local: AudioCopy?, returned: AudioQuality?, manual: Boolean): Boolean =
    local?.tier != null && returned != null && (local.tier == returned || !manual && local.tier > returned)
