package app.qsmusic.core.designsystem.component

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.qsmusic.core.model.UiText

private fun Context.appUri() = Uri.fromParts("package", packageName, null)

private fun Context.launchSettings(vararg pages: Intent, launch: (Intent) -> Unit): Boolean {
    for (page in pages) {
        try {
            launch(page)
            return true
        } catch (_: ActivityNotFoundException) {
            // Some ROMs only expose the general settings page.
        } catch (_: SecurityException) {
            // A vendor may reserve a specific page for its own settings app.
        }
    }
    app.qsmusic.core.model.PhoneNotices.show(UiText.PageUnavailable())
    return false
}

fun Context.openPermissionSettings(notifications: Boolean = false): Boolean {
    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri())
    return if (notifications) {
        val page = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        launchSettings(page, details) { startActivity(it) }
    } else {
        launchSettings(details) { startActivity(it) }
    }
}

@Composable
private fun rememberOverlayGrant(): androidx.compose.runtime.MutableState<Boolean> {
    val context = LocalContext.current
    val grant = remember(context) { mutableStateOf(Settings.canDrawOverlays(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        grant.value = Settings.canDrawOverlays(context)
    }
    return grant
}

@Composable
fun overlayEnabled(preference: Boolean): Boolean = preference && rememberOverlayGrant().value

internal enum class OverlayAction { Request, Enable, Disable, Ignore }

internal fun overlayAction(wanted: Boolean, granted: Boolean, pending: Boolean): OverlayAction = when {
    pending -> OverlayAction.Ignore
    !wanted -> OverlayAction.Disable
    granted -> OverlayAction.Enable
    else -> OverlayAction.Request
}

internal fun completeOverlayRequest(pending: Boolean, granted: Boolean) = pending && granted

class OverlayControl internal constructor(
    val enabled: Boolean,
    val needsPermission: Boolean,
    val change: (Boolean) -> Unit,
)

@Composable
fun rememberOverlayControl(preference: Boolean, save: (Boolean) -> Unit): OverlayControl {
    val context = LocalContext.current
    var granted by rememberOverlayGrant()
    var pending by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Settings may return RESULT_CANCELED even on success. Only the requesting entry can commit.
        granted = Settings.canDrawOverlays(context)
        val enable = completeOverlayRequest(pending, granted)
        pending = false
        if (enable && !preference) save(true)
    }
    return OverlayControl(preference && granted, !granted) { wanted ->
        granted = Settings.canDrawOverlays(context)
        when (overlayAction(wanted, granted, pending)) {
            OverlayAction.Request -> {
                pending = true
                val scoped = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, context.appUri())
                val general = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                if (!context.launchSettings(scoped, general) { launcher.launch(it) }) pending = false
            }
            OverlayAction.Enable -> save(true)
            OverlayAction.Disable -> save(false)
            OverlayAction.Ignore -> Unit
        }
    }
}
