package app.qsmusic.feature.settings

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
    val links = LocalUriHandler.current
    val zh = context.resources.configuration.locales[0].language == "zh"
    fun tr(cn: String, en: String) = if (zh) cn else en
    var open by remember { mutableStateOf(false) }
    var installed by remember { mutableStateOf(SoloistManager.installed(context)) }
    var enabled by remember(account) {
        mutableStateOf(
            SoloistSettings.enabled(context) &&
                SoloistSettings.available(context) &&
                SoloistManager.configured(context, account),
        )
    }
    val label = tr("播放方式", "Playback method")
    SettingsGroup {
        SettingsRow(
            title = label,
            icon = R.drawable.ic_settings,
            value = if (enabled) "Soloist" else "WebView",
            onClick = { open = true },
        )
    }
    if (!open) return

    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var messageIsError by remember { mutableStateOf(false) }
    var key by remember(account) { mutableStateOf("") }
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
            setStatus(tr("暂时无法检查更新", "Cannot check for updates"), error = true)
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
            setStatus(tr("无法打开浏览器", "Browser unavailable"), error = true)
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
            setStatus(tr("请先切换到其他音源再操作", "Switch away from Soloist first."), error = true)
            return
        }
        busy = true
        setStatus("")
        scope.launch {
            try {
                block()
            } catch (_: TimeoutCancellationException) {
                setStatus(tr("配对超时，请确认设备处于同一 Wi-Fi", "Pairing timed out. Check Wi-Fi."), error = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SoloistManager.PairError) {
                setStatus(
                    when (e.reason) {
                        SoloistManager.Failure.DISCOVERY -> tr("设备注册失败，请检查 Wi-Fi 和本地网络权限", "Check Wi-Fi and local network access.")
                        SoloistManager.Failure.START -> tr("Soloist 启动超时，请检查组件更新", "Soloist startup timed out. Check for updates.")
                        SoloistManager.Failure.DNS -> tr("无法解析 Spotify 地址，请检查 DNS", "Cannot resolve Spotify. Check DNS.")
                        SoloistManager.Failure.NETWORK -> tr("无法连接 Spotify，请检查网络", "Cannot connect to Spotify. Check your network.")
                        SoloistManager.Failure.LOST -> tr("Soloist 连接中断，请检查密钥和组件版本", "Soloist disconnected. Check the key and version.")
                    },
                    error = true,
                )
            } catch (_: SoloistManager.Expired) {
                setStatus(tr("组件已过期，请检查组件更新", "Soloist expired. Check for an update."), error = true)
            } catch (_: SoloistManager.Corrupt) {
                setStatus(tr("组件校验失败，请修复", "Verification failed. Repair Soloist."), error = true)
            } catch (_: IllegalArgumentException) {
                setStatus(
                    if (progress >= 0) tr("下载包与签名清单不符，请检查组件更新", "Build mismatch. Check for a component update.")
                    else tr("请检查 Soloist API Key", "Check your Soloist API key."),
                    error = true,
                )
            } catch (_: Exception) {
                setStatus(tr("操作未完成，请检查网络与配置", "Check your connection and configuration."), error = true)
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
                    setStatus(tr("签名清单已验证", "Signed list verified") + " · " + verified.label)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    setStatus(tr("清单无效或已过期", "Invalid or outdated build list"), error = true)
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
                    !result.online -> setStatus(tr("在线清单暂不可用，保留本地校验", "Offline · local verification retained"))
                    result.newer -> setStatus(tr("发现新版本", "Update available") + " · " + result.label)
                    result.damaged -> setStatus(tr("组件文件损坏，请修复", "Component damaged · repair required"), error = true)
                    else -> setStatus(tr("已是最新审核版本", "Up to date"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                setStatus(tr("清单校验失败", "Build list verification failed"), error = true)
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
        setStatus(tr("安装完成", "Installed") + " · " + build.label)
    }

    fun pair() = runAction {
        pairing = currentCoroutineContext().job
        setStatus(tr("正在启动 Soloist 本地设备…", "Starting Soloist local device…"))
        SoloistManager.pair(context, account.orEmpty(), key) { device ->
            pairingDevice = device.ifBlank { "QsMusic Soloist" }
            if (deadline == 0L) deadline = android.os.SystemClock.elapsedRealtime() + 90_000
            setStatus(tr("设备「$pairingDevice」已就绪，请按下方步骤在 Spotify 中完成连接", "Device \"$pairingDevice\" is ready. Follow the steps below in Spotify."))
        }
        key = ""
        prefer(true)
        showSetup = false
        setStatus(tr("配对成功，将在下首歌生效", "Paired · active on next track"))
    }

    val localNetwork = "android.permission.ACCESS_LOCAL_NETWORK"
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) pair()
        else {
            prefer(false)
            setStatus(tr("配对需要本地网络权限，已保持 WebView", "Local network permission required. Kept WebView."), error = true)
        }
    }

    QsGlasmioSheet(title = label, onDismissRequest = { open = false }) {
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
                        info?.damaged == true -> tr("组件校验失败 · 需修复", "Integrity check failed · repair needed")
                        !installed -> listOfNotNull(tr("原生音频流 · 需按需安装", "Native PCM · install on demand"), info?.sizeMb).joinToString(" · ")
                        !saved -> tr("已安装 · 待填写 API Key 并配对", "Installed · pair with API key to enable")
                        else -> listOfNotNull(tr("原生音频流 · 支持均衡器与律动", "Native PCM · EQ & reactive support"), info?.installedLabel).joinToString(" · ")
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
                                    color = Qs.colors.accent,
                                )
                                !soloistReady -> Text(
                                    if (!installed) tr("去安装", "Install") else tr("去配置", "Setup"),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                    color = Qs.colors.accent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Qs.colors.accent.copy(alpha = 0.12f))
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
                val tint = if (messageIsError) Color(0xFFFF3B30) else Qs.colors.accent
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                    color = if (messageIsError) tint else Qs.colors.label,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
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
                        if (!installed) tr("安装 SOLOIST 组件", "INSTALL SOLOIST") else tr("SOLOIST 配对配置", "SOLOIST SETUP"),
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
                                tr(
                                    "组件将直接从 Spotify 官方下载并校验签名，官方版本有效期为发布后 90 天。",
                                    "Downloaded directly from Spotify with signature verification. Official builds remain valid for 90 days.",
                                ),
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
                                    color = Qs.colors.accent,
                                    trackColor = Qs.colors.fill,
                                )
                            }
                            val canInstall = !locked && info != null && !info.damaged
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Qs.colors.accent)
                                    .alpha(if (canInstall) 1f else 0.45f)
                                    .clickable(enabled = canInstall) { install() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    when {
                                        progress >= 0 -> tr("正在下载", "Downloading") + " $progress%"
                                        busy -> tr("正在安装…", "Installing…")
                                        else -> tr("下载并安装", "Download and install") + (info?.sizeMb?.let { " ($it)" } ?: "")
                                    },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White,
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
                                    tr("获取个人 API Key", "Get personal API key"),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = Qs.colors.label,
                                )
                                Text(
                                    "Premium ↗",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Qs.colors.accent,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Qs.colors.fill)
                                    .padding(horizontal = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                    if (key.isEmpty()) {
                                        Text(
                                            if (saved) tr("已加密保存 · 留空复用现有密钥", "Saved · leave blank to reuse")
                                            else tr("粘贴 Soloist API Key", "Paste Soloist API Key"),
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
                                        cursorBrush = SolidColor(Qs.colors.accent),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                if (key.isNotEmpty()) {
                                    Text(
                                        if (showKey) tr("隐藏", "Hide") else tr("显示", "Show"),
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
                                    tr("配对步骤（需连接 Wi-Fi）", "How to pair (Wi-Fi required)"),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Qs.colors.label,
                                )
                                Text(
                                    tr(
                                        "1. 点上方「获取个人 API Key」生成密钥并粘贴到输入框（已加密保存于本机）。\n2. 点击下方「配对并启用」，等待本地设备「$pairingDevice」启动。\n3. 打开 Spotify 客户端播放任意一首歌，点播放页左下角「连接设备」图标，在设备列表中选择「$pairingDevice」即可自动完成配对。",
                                        "1. Tap \"Get personal API key\" above, generate a key, and paste it here (encrypted locally).\n2. Tap \"Pair and enable\" to start \"$pairingDevice\" on your Wi-Fi.\n3. Open Spotify, play any track, tap the Connect icon at the bottom-left, and choose \"$pairingDevice\" to finish pairing.",
                                    ),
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
                                            .height(46.dp)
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
                                            tr("取消", "Cancel"),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                                            color = Qs.colors.label,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(Qs.colors.accent)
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
                                                        tr("请手动打开 Spotify，播放任意歌曲后在「连接设备」中选择「$pairingDevice」", "Open Spotify manually, play any song, and select \"$pairingDevice\" in Connect."),
                                                        error = true,
                                                    )
                                                }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            if (deadline != 0L) tr("打开 Spotify", "Open Spotify") + " · ${seconds}s"
                                            else tr("正在等待设备就绪…", "Preparing…"),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = Color.White,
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
                                        .background(Qs.colors.accent)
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
                                            busy -> tr("正在配对…", "Pairing…")
                                            account.isNullOrEmpty() -> tr("等待 Spotify 账号信息", "Waiting for Spotify profile")
                                            saved -> tr("重新配对并启用", "Re-pair and enable")
                                            else -> tr("配对并启用", "Pair and enable")
                                        },
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color.White,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    tr("组件管理", "COMPONENT"),
                    style = MaterialTheme.typography.labelMedium,
                    color = Qs.colors.secondaryLabel,
                    modifier = Modifier.padding(start = 12.dp),
                )
                SettingsGroup {
                    if (installed) {
                        SettingsRow(
                            title = tr("检查组件更新", "Check for updates"),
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
                            title = if (info.damaged) tr("修复组件", "Repair component") else tr("更新组件", "Update component"),
                            value = if (progress >= 0) "$progress%" else info.label,
                            showChevron = false,
                            onClick = if (locked) null else ({ install() }),
                        )
                        SettingsDivider(withIcon = false)
                    }
                    if (installed && saved && !showSetup && pairing == null) {
                        SettingsRow(
                            title = tr("重新配对或更换密钥", "Re-pair or change API key"),
                            showChevron = true,
                            onClick = if (locked) null else ({ showSetup = true }),
                        )
                        SettingsDivider(withIcon = false)
                    }
                    SettingsRow(
                        title = tr("导入签名清单", "Import signed build list"),
                        showChevron = false,
                        onClick = if (locked) null else ({ importSpec.launch(arrayOf("*/*")) }),
                    )
                    if (installed) {
                        SettingsDivider(withIcon = false)
                        SettingsRow(
                            title = tr("移除 Soloist", "Remove Soloist"),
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
                    tr("官方下载说明 ↗", "Official downloads ↗"),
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
            title = tr("移除 Soloist？", "Remove Soloist?"),
            message = tr("将删除本地组件、已保存密钥和配对记录，并切回 WebView 播放。", "Deletes the local component, saved key, and pairing record, and switches back to WebView."),
            confirmLabel = tr("移除", "Remove"),
            cancelLabel = tr("取消", "Cancel"),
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
