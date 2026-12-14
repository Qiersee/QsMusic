// Modified by QsMusic: upstream plays Tapback artwork extracted from iOS (Apple material, not covered by Apache-2.0).
// Those resources are removed here and the reaction artwork is an empty placeholder. QsMusic does not use message reactions.
package io.github.neoruaa.glasmio.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The six classic Tapback image sequences, played once when their picker appears. */
enum class GlasmioMessageReactionArtwork {
    Heart, ThumbsUp, ThumbsDown, Laugh, Exclamation, Question,
}

@Composable
internal fun TapbackArtwork(artwork: GlasmioMessageReactionArtwork, modifier: Modifier = Modifier) {
    Box(modifier)
}
