package app.qsmusic.core.designsystem.component

import androidx.compose.runtime.Immutable

enum class StartupBannerKind {
    FeedbackReply,
    AppUpdate,
}

@Immutable
data class StartupBannerDecision(
    val kind: StartupBannerKind,
    val updateUrl: String? = null,
)

fun resolveStartupBanner(
    feedbackBanner: Boolean,
    inFeedbackScreen: Boolean,
    updateUrl: String?,
): StartupBannerDecision? = when {
    feedbackBanner && !inFeedbackScreen -> StartupBannerDecision(StartupBannerKind.FeedbackReply)
    !updateUrl.isNullOrBlank() -> StartupBannerDecision(StartupBannerKind.AppUpdate, updateUrl = updateUrl)
    else -> null
}
