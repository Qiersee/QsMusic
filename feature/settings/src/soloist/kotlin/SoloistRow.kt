package app.qsmusic.feature.settings

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import app.qsmusic.core.model.UiText
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.data.spotify.SoloistSettings
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.*
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.soloist.SoloistManager
import kotlinx.coroutines.*

@Composable
internal fun SoloistRow(account: String?) {
    if ("arm64-v8a" !in Build.SUPPORTED_64_BIT_ABIS) return
    val context = LocalContext.current
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val links = LocalUriHandler.current
    var open by remember { mutableStateOf(false) }
    var installed by remember { mutableStateOf(SoloistManager.installed(context)) }
    var enabled by remember(account) {
        mutableStateOf(
            SoloistSettings.enabled(context) &&
                SoloistSettings.available(context) &&
                SoloistManager.configured(context, account),
        )
    }
    val label = UiText.SoloPlaybackMethod()
    SettingsGroup {
        SettingsRow(
            title = label,
            icon = R.drawable.ic_settings,
            value = if (enabled) "Soloist" else "WebView",
            onClick = { open = true },
        )
    }
    // Keep an interrupted draft in this screen only. Never write it to saved instance state.
    var key by remember(account) { mutableStateOf("") }
    if (!open) return

    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var messageIsError by remember { mutableStateOf(false) }
    var showKey by remember { mutableStateOf(false) }
    var saved by remember(account, installed) { mutableStateOf(SoloistManager.configured(context, account)) }
    var update by remember { mutableStateOf<SoloistManager.Update?>(null) }
    var checking by remember { mutableStateOf(false) }
    var showSetup by remember { mutableStateOf(!installed || !saved) }
    var deleting by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(-1) }
    var pairingDevice by remember { mutableStateOf("QsMusic Soloist") }

    fun setStatus(text: String, error: Boolean = false) {
        message = text
        messageIsError = error
    }

    LaunchedEffect(Unit) {
        checking = true
        try {
            update = SoloistManager.inspect(context, online = false)
            if (installed && update?.newer != true) update = SoloistManager.inspect(context)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            setStatus(UiText.UpdateCheckFailed(), error = true)
        } finally {
            checking = false
        }
    }

    fun prefer(on: Boolean) {
        SoloistSettings.enable(context, on)
        enabled = on
    }

    fun visit(url: String) {
        runCatching { links.openUri(url) }.onFailure {
            setStatus(UiText.SoloNoBrowser(), error = true)
        }
    }

    var pairing by remember { mutableStateOf<Job?>(null) }
    var deadline by remember { mutableLongStateOf(0L) }
    var seconds by remember { mutableIntStateOf(90) }
    LaunchedEffect(deadline) {
        while (deadline > 0L) {
            seconds = ((deadline - android.os.SystemClock.elapsedRealtime() + 999) / 1000).toInt().coerceIn(0, 90)
            if (seconds == 0) break
            delay(1000)
        }
    }

    fun runAction(block: suspend () -> Unit) {
        if (busy || checking) return
        if (SoloistManager.running()) {
            setStatus(UiText.SoloSwitchFirst(), error = true)
            return
        }
        busy = true
        setStatus("")
        scope.launch {
            try {
                block()
            } catch (_: TimeoutCancellationException) {
                setStatus(UiText.SoloPairTimeout(), error = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SoloistManager.PairError) {
                setStatus(
                    when (e.reason) {
                        SoloistManager.Failure.DISCOVERY -> UiText.SoloDiscovery()
                        SoloistManager.Failure.START -> UiText.SoloStartTimeout()
                        SoloistManager.Failure.DNS -> UiText.SoloDns()
                        SoloistManager.Failure.NETWORK -> UiText.SoloNetwork()
                        SoloistManager.Failure.LOST -> UiText.SoloLost()
                    },
                    error = true,
                )
            } catch (_: SoloistManager.Expired) {
                setStatus(UiText.SoloExpired(), error = true)
            } catch (_: SoloistManager.Corrupt) {
                setStatus(UiText.SoloVerify(), error = true)
            } catch (_: IllegalArgumentException) {
                setStatus(
                    if (progress >= 0) UiText.SoloMismatch()
                    else UiText.SoloCheckKey(),
                    error = true,
                )
            } catch (_: Exception) {
                setStatus(UiText.SoloCheckConfig(), error = true)
            } finally {
                pairing = null
                deadline = 0L
                busy = false
                progress = -1
                saved = SoloistManager.configured(context, account)
                installed = SoloistManager.installed(context)
            }
        }
    }

    val importSpec = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null && !busy && !checking) {
            scope.launch {
                checking = true
                try {
                    val verified = SoloistManager.inspect(context, uri = uri)
                    update = verified
                    setStatus(UiText.SoloListVerified() + " · " + verified.label)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    setStatus(UiText.SoloInvalidList(), error = true)
                } finally {
                    checking = false
                }
            }
        }
    }

    fun checkUpdate() {
        if (busy || checking) return
        checking = true
        scope.launch {
            try {
                val result = SoloistManager.inspect(context)
                if (result.online || update == null) update = result
                when {
                    !result.online -> setStatus(UiText.SoloOffline())
                    result.newer -> setStatus(UiText.SoloAvailable() + " · " + result.label)
                    result.damaged -> setStatus(UiText.SoloDamaged(), error = true)
                    else -> setStatus(UiText.UpToDate())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                setStatus(UiText.SoloInvalidSignature(), error = true)
            } finally {
                checking = false
            }
        }
    }

    fun install() = runAction {
        progress = 0
        val selected = update
        val build = if (selected?.online == true) selected else SoloistManager.inspect(context)
        SoloistManager.install(context, build) { progress = it }
        update = SoloistManager.inspect(context, online = false)
        setStatus(UiText.SoloInstalled() + " · " + build.label)
    }

    fun pair() = runAction {
        pairing = currentCoroutineContext().job
        setStatus(UiText.SoloStarting())
        SoloistManager.pair(context, account.orEmpty(), key) { device ->
            pairingDevice = device.ifBlank { "QsMusic Soloist" }
            if (deadline == 0L) deadline = android.os.SystemClock.elapsedRealtime() + 90_000
            setStatus(UiText.SoloReady(pairingDevice))
        }
        key = ""
        prefer(true)
        showSetup = false
        setStatus(UiText.SoloPaired())
    }

    val localNetwork = "android.permission.ACCESS_LOCAL_NETWORK"
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) pair()
        else {
            prefer(false)
            setStatus(UiText.SoloPermission(), error = true)
        }
    }

    QsGlasmioSheet(title = label, onDismissRequest = { pairing?.cancel(); open = false }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val info = update
            val locked = busy || checking
            val soloistReady = installed && saved && info?.damaged != true

            SpotifyEngineChoice(
                soloist = enabled,
                busy = locked,
                chooseWeb = {
                    prefer(false)
                    setStatus("")
                },
                soloistOption = {
                    val sub = when {
                        info?.damaged == true -> UiText.SoloVerify()
                        !installed -> listOfNotNull(UiText.SoloInstallHint(), info?.sizeMb).joinToString(" · ")
                        !saved -> UiText.SoloPairHint()
                        else -> listOfNotNull(UiText.SoloNativeAudio(), info?.installedLabel).joinToString(" · ")
                    }
                    SettingsRow(
                        title = "Spotify Soloist",
                        subtitle = sub,
                        showChevron = false,
                        onClick = if (locked) null else ({
                            if (soloistReady) {
                                if (Build.VERSION.SDK_INT >= 37 &&
                                    context.checkSelfPermission(localNetwork) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                ) {
                                    permission.launch(localNetwork)
                                } else {
                                    prefer(true)
                                    setStatus("")
                                }
                            } else {
                                showSetup = true
                            }
                        }),
                        trailing = {
                            when {
                                enabled -> Text(
                                    "✓",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Qs.colors.action,
                                )
                                !soloistReady -> Text(
                                    if (!installed) UiText.SoloInstall() else UiText.SoloSetup(),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                    color = Qs.colors.onSelected,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Qs.colors.selectedSurface)
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        },
                    )
                },
            )

            AnimatedVisibility(
                visible = message.isNotEmpty(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                val tint = if (messageIsError) Qs.colors.danger else Qs.colors.action
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                    color = if (messageIsError) tint else Qs.colors.label,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .background(tint.copy(alpha = if (messageIsError) 0.10f else 0.08f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }

            AnimatedVisibility(
                visible = showSetup || pairing != null || !installed || !saved,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (!installed) UiText.SoloInstallTitle() else UiText.SoloPairTitle(),
                        style = MaterialTheme.typography.labelMedium,
                        color = Qs.colors.secondaryLabel,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Qs.colors.secondaryBackground)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (!installed) {
                            Text(
                                UiText.SoloDownloadInfo(),
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                color = Qs.colors.secondaryLabel,
                            )
                            if (progress >= 0) {
                                LinearProgressIndicator(
                                    progress = { (progress / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = Qs.colors.action,
                                    trackColor = Qs.colors.fill,
                                )
                            }
                            val canInstall = !locked && info != null && !info.damaged
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Qs.colors.action)
                                    .alpha(if (canInstall) 1f else 0.45f)
                                    .clickable(enabled = canInstall) { install() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    when {
                                        progress >= 0 -> UiText.DownloadingPercent(progress)
                                        busy -> UiText.SoloInstalling()
                                        else -> UiText.SoloDownloadInstall() + (info?.sizeMb?.let { " ($it)" } ?: "")
                                    },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = Qs.colors.onAction,
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { visit("https://developer.spotify.com/dashboard/soloist") }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    UiText.SoloGetKey(),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = Qs.colors.label,
                                )
                                Text(
                                    "Premium ↗",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Qs.colors.action,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Qs.colors.fill)
                                    .padding(horizontal = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                    if (key.isEmpty()) {
                                        Text(
                                            if (saved) UiText.SoloSavedKey()
                                            else UiText.SoloPasteKey(),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Qs.colors.tertiaryLabel,
                                        )
                                    }
                                    BasicTextField(
                                        value = key,
                                        onValueChange = { if (it.length <= 4096) key = it },
                                        enabled = !busy,
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = Qs.colors.label),
                                        cursorBrush = SolidColor(Qs.colors.action),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                                        modifier = Modifier.fillMaxWidth().semantics {
                                            contentDescription = if (saved) UiText.SoloSavedKey() else UiText.SoloPasteKey()
                                        },
                                    )
                                }
                                if (key.isNotEmpty()) {
                                    Text(
                                        if (showKey) UiText.Hide() else UiText.Show(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Qs.colors.secondaryLabel,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable { showKey = !showKey }
                                            .padding(horizontal = 6.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Qs.colors.fill.copy(alpha = 0.55f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    UiText.SoloPairHelp(),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Qs.colors.label,
                                )
                                Text(
                                    UiText.SoloSteps(pairingDevice),
                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                                    color = Qs.colors.secondaryLabel,
                                )
                            }
                            if (pairing != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(Qs.colors.fill)
                                            .clickable {
                                                pairing?.cancel()
                                                setStatus("")
                                            }
                                            .padding(horizontal = 20.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            UiText.Cancel(),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                                            color = Qs.colors.label,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(Qs.colors.action)
                                            .clickable {
                                                runCatching {
                                                    context.startActivity(
                                                        android.content.Intent(
                                                            android.content.Intent.ACTION_VIEW,
                                                            android.net.Uri.parse("spotify:home"),
                                                        ).setPackage("com.spotify.music"),
                                                    )
                                                }.onFailure {
                                                    setStatus(
                                                        UiText.SoloManual(pairingDevice),
                                                        error = true,
                                                    )
                                                }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            if (deadline != 0L) UiText.SoloOpen() + " · " + UiText.SecondsShort(seconds)
                                            else UiText.SoloWaiting(),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = Qs.colors.onAction,
                                        )
                                    }
                                }
                            } else {
                                val canPair = !locked && info != null && !info.damaged && !account.isNullOrEmpty() && (saved || key.isNotBlank())
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Qs.colors.action)
                                        .alpha(if (canPair) 1f else 0.45f)
                                        .clickable(enabled = canPair) {
                                            if (Build.VERSION.SDK_INT >= 37 &&
                                                context.checkSelfPermission(localNetwork) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                            ) {
                                                permission.launch(localNetwork)
                                            } else {
                                                pair()
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        when {
                                            busy -> UiText.SoloPairing()
                                            account.isNullOrEmpty() -> UiText.SoloWaitAccount()
                                            saved -> UiText.SoloPairAgain()
                                            else -> UiText.SoloPairEnable()
                                        },
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Qs.colors.onAction,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    UiText.SoloComponent(),
                    style = MaterialTheme.typography.labelMedium,
                    color = Qs.colors.secondaryLabel,
                    modifier = Modifier.padding(start = 12.dp),
                )
                SettingsGroup {
                    if (installed) {
                        SettingsRow(
                            title = UiText.UpdateCheck(),
                            showChevron = false,
                            onClick = if (locked) null else ({ checkUpdate() }),
                            trailing = {
                                if (checking) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = Qs.colors.secondaryLabel,
                                    )
                                } else {
                                    info?.installedLabel?.let {
                                        Text(
                                            it,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Qs.colors.secondaryLabel,
                                        )
                                    }
                                }
                            },
                        )
                        SettingsDivider(withIcon = false)
                    }
                    if (installed && info != null && (info.newer || info.damaged)) {
                        SettingsRow(
                            title = if (info.damaged) UiText.SoloRepair() else UiText.SoloUpdate(),
                            value = if (progress >= 0) java.text.NumberFormat.getPercentInstance(locale).format(progress / 100.0) else info.label,
                            showChevron = false,
                            onClick = if (locked) null else ({ install() }),
                        )
                        SettingsDivider(withIcon = false)
                    }
                    if (installed && saved && !showSetup && pairing == null) {
                        SettingsRow(
                            title = UiText.SoloChangeKey(),
                            showChevron = true,
                            onClick = if (locked) null else ({ showSetup = true }),
                        )
                        SettingsDivider(withIcon = false)
                    }
                    SettingsRow(
                        title = UiText.SoloImportList(),
                        showChevron = false,
                        onClick = if (locked) null else ({ importSpec.launch(arrayOf("*/*")) }),
                    )
                    if (installed) {
                        SettingsDivider(withIcon = false)
                        SettingsRow(
                            title = UiText.SoloRemove(),
                            destructive = true,
                            showChevron = false,
                            onClick = if (locked) null else ({ deleting = true }),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    UiText.SoloOfficial(),
                    style = MaterialTheme.typography.labelMedium,
                    color = Qs.colors.secondaryLabel,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { visit("https://developer.spotify.com/personal/documentation/soloist/reference/downloads-and-updates") }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
                Text("·", color = Qs.colors.tertiaryLabel, style = MaterialTheme.typography.labelMedium)
                Text(
                    "Square (GPL-3.0) ↗",
                    style = MaterialTheme.typography.labelMedium,
                    color = Qs.colors.secondaryLabel,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { visit("https://github.com/Lelonio/Square/tree/3a759d325f6b27d9c0ab1e38500118f58faee13b/soloist") }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }

    if (deleting) {
        QsConfirmSheet(
            title = UiText.SoloRemoveTitle(),
            message = UiText.SoloRemoveBody(),
            confirmLabel = UiText.Remove(),
            cancelLabel = UiText.Cancel(),
            destructive = true,
            onConfirm = {
                deleting = false
                runAction {
                    SoloistManager.remove(context)
                    prefer(false)
                    update = SoloistManager.inspect(context, online = false)
                    key = ""
                    showSetup = true
                }
            },
            onDismissRequest = { deleting = false },
        )
    }
}
