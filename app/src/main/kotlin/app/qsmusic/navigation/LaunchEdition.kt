package app.qsmusic.navigation

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import app.qsmusic.core.model.AppSettings

internal data class LaunchEdition(
    val version: Long, val tab: String, val special: Boolean, val poster: Boolean, val notes: Boolean,
    val skipped: Boolean,
)

internal fun launchEdition(context: Context, config: AppSettings): LaunchEdition {
    val version = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
    val prefs = context.getSharedPreferences("release_notes", Context.MODE_PRIVATE)
    val displayed = maxOf(prefs.getLong("displayed", 0L), prefs.getLong("skipped", 0L))
    return launchEdition(version, displayed, config, java.time.LocalDate.now())
}

internal fun launchEdition(version: Long, displayed: Long, config: AppSettings, today: java.time.LocalDate): LaunchEdition {
    val pending = pendingChangelog(version, displayed) > 0L
    val special = yearEdition(version, today)
    return LaunchEdition(version, config.personalization.startup.name, special,
        pending && special && !config.skipWelcome, pending && !config.skipReleaseNotes,
        pending && config.skipReleaseNotes && (!special || config.skipWelcome))
}

private fun Context.completeEdition(version: Long) {
    getSharedPreferences("release_notes", Context.MODE_PRIVATE).edit().putLong("displayed", version).apply()
}

@Composable
internal fun MarkEditionShown(version: Long) {
    val context = LocalContext.current.applicationContext
    LaunchedEffect(version) {
        withFrameMillis { }
        context.completeEdition(version)
    }
}

// Resolve the upgrade route before composing the home graph. Never wait on the online update check.
@Composable
internal fun StartupWelcome(edition: LaunchEdition, powerSaving: Boolean): Boolean {
    val context = LocalContext.current.applicationContext
    var showing by rememberSaveable(edition.version) {
        mutableStateOf(edition.special && (edition.poster || edition.notes))
    }
    if (edition.skipped) {
        LaunchedEffect(edition.version) {
            withFrameMillis { }
            context.getSharedPreferences("release_notes", Context.MODE_PRIVATE)
                .edit().putLong("skipped", edition.version).apply()
        }
    }
    if (showing && edition.special) {
        YearWelcome(powerSaving, startOnNotes = !edition.poster, includeNotes = edition.notes,
            onNotesShown = { context.completeEdition(edition.version) },
            close = {
                context.completeEdition(edition.version)
                showing = false
            })
    }
    return showing && edition.special
}
