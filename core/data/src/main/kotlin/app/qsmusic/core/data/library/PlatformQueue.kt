package app.qsmusic.core.data.library

import app.qsmusic.core.model.Track

internal fun mixPlatformQueues(lists: List<List<Track>>): List<Track> =
    (0 until (lists.maxOfOrNull { it.size } ?: 0))
        .flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }
        .distinctBy { it.key }
