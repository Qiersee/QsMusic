package app.qsmusic.feature.settings

import app.qsmusic.core.designsystem.theme.QsText as Text
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.provider.MediaStore
import android.webkit.CookieManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.qishui.QishuiApi
import app.qsmusic.core.data.qishui.QishuiProfile
import app.qsmusic.core.data.qishui.QishuiQrSession
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.component.GlassPillButton
import app.qsmusic.core.designsystem.component.OnScrollToTop
import app.qsmusic.core.designsystem.component.PillButton
import app.qsmusic.core.designsystem.component.QsGlasmioSheet
import app.qsmusic.core.designsystem.component.SettingsGroup
import app.qsmusic.core.designsystem.component.SettingsRow
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.UiText
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class QishuiViewModel @Inject constructor(
    val qishui: QishuiApi,
) : ViewModel() {
    val profile: StateFlow<QishuiProfile?> = qishui.profile
    val loggedIn: StateFlow<Boolean> = qishui.loggedIn

    fun completeQrLogin(cookieHeader: String, onDone: () -> Unit) {
        val normalized = normalizeCookieInput(cookieHeader)
        qishui.saveCookie(normalized)
        viewModelScope.launch {
            qishui.refreshProfile()
            onDone()
        }
    }

    fun logout(onDone: () -> Unit) {
        qishui.logout()
        runCatching { CookieManager.getInstance().removeAllCookies(null) }
        onDone()
    }

    private fun normalizeCookieInput(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.contains('=')) trimmed else "sessionid=$trimmed"
    }
}

@Composable
fun QishuiLoginScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onLoggedIn: () -> Unit,
    onOpenFeatures: () -> Unit = {},
    viewModel: QishuiViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val poller = remember(activity, viewModel.qishui) {
        activity?.let { QishuiPassportPoller(it, viewModel.qishui) }
    }
    DisposableEffect(poller) {
        onDispose { poller?.destroy() }
    }

    var session by remember { mutableStateOf<QishuiQrSession?>(null) }
    var status by remember { mutableStateOf(UiText.GeneratingQrCode()) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var savedNote by remember { mutableStateOf<String?>(null) }
    var completed by remember { mutableStateOf(false) }
    var verifyInput by remember { mutableStateOf<QishuiVerifyActivity.Input?>(null) }
    var verifyLaunched by remember { mutableStateOf(false) }
    var verifyTicket by remember { mutableStateOf<String?>(null) }
    var showCookieSheet by remember { mutableStateOf(false) }
    var cookieInput by remember { mutableStateOf("") }

    val verifyLauncher = rememberLauncherForActivityResult(QishuiVerifyActivity.Contract()) { ticket ->
        if (!ticket.isNullOrBlank()) {
            verifyTicket = ticket
            verifyInput = null
            status = "验证通过，正在完成登录…"
        }
    }

    LaunchedEffect(refreshKey, poller) {
        if (completed) return@LaunchedEffect
        session = null
        verifyInput = null
        verifyLaunched = false
        verifyTicket = null
        status = UiText.GeneratingQrCode()
        poller?.resetSession()

        val qr = runCatching { viewModel.qishui.createQrSession() }.getOrElse {
            status = it.message ?: UiText.CouldnTLoadQrCode()
            return@LaunchedEffect
        }
        session = qr
        status = UiText.ScanWithTheApp(UiText.Qishui())

        if (poller == null) {
            status = UiText.CouldnTLoadQrCode()
            return@LaunchedEffect
        }

        var scannedOnce = false
        while (isActive && !completed) {
            delay(if (verifyTicket != null) 800L else 2_800L)
            val spec = viewModel.qishui.buildQrPollSpec(qr, verifyTicket)
            when (val outcome = poller.pollOnce(spec)) {
                QishuiPollOutcome.Waiting -> {
                    if (!scannedOnce) status = UiText.ScanWithTheApp(UiText.Qishui())
                }
                QishuiPollOutcome.Scanned -> {
                    scannedOnce = true
                    status = UiText.ScannedConfirmOnYourPhone()
                }
                is QishuiPollOutcome.NeedVerify -> {
                    scannedOnce = true
                    status = outcome.description ?: "请完成二次验证"
                    val jsUrl = outcome.verifyUrl
                    val rawJson = outcome.rawDataJson
                    if (!jsUrl.isNullOrBlank() && !rawJson.isNullOrBlank()) {
                        val nextInput = QishuiVerifyActivity.Input(jsUrl, rawJson)
                        verifyInput = nextInput
                        if (!verifyLaunched && verifyTicket == null) {
                            verifyLaunched = true
                            verifyLauncher.launch(nextInput)
                        }
                    }
                }
                QishuiPollOutcome.RateLimited -> {
                    delay(2_500)
                }
                QishuiPollOutcome.Expired -> {
                    status = UiText.QrCodeExpiredRefreshToTryAgain()
                    break
                }
                is QishuiPollOutcome.Confirmed -> {
                    completed = true
                    status = UiText.SignedInSuccessfully()
                    viewModel.completeQrLogin(outcome.cookieHeader, onLoggedIn)
                    break
                }
                is QishuiPollOutcome.Error -> {
                    status = outcome.message
                    delay(1_500)
                }
            }
        }
    }

    val bitmap = remember(session?.qishuiScanUrl) { session?.qishuiScanUrl?.let(::encodeQishuiQr) }
    val scrollState = rememberScrollState()
    OnScrollToTop { scrollState.animateScrollTo(0) }

    GlassPage(
        onBack,
        contentPadding,
        title = UiText.Qishui(),
        background = Qs.colors.background,
        actions = { backdrop ->
            GlassPillButton(backdrop, UiText.EnabledFeatures(), onClick = onOpenFeatures)
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(padding)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(UiText.SignInTo(UiText.Qishui()), style = MaterialTheme.typography.headlineMedium, color = Qs.colors.label)
            Spacer(Modifier.height(24.dp))
            Box(
                Modifier
                    .size(220.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White)
                    .padding(14.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (bitmap != null) {
                    Image(bitmap.asImageBitmap(), UiText.QrCode(), Modifier.fillMaxSize())
                } else {
                    CircularProgressIndicator(color = Qs.colors.accent)
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(status, style = MaterialTheme.typography.bodyLarge, color = Qs.colors.secondaryLabel, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            verifyInput?.let { vIn ->
                PillButton("前往完成二次验证", onClick = { verifyLauncher.launch(vIn) })
                Spacer(Modifier.height(10.dp))
            }
            if (bitmap != null) {
                PillButton(UiText.SaveQrCodeToGallery(), onClick = {
                    savedNote = if (saveQishuiQr(context, bitmap)) UiText.SavedToGallery() else UiText.CouldnTSave()
                })
                Spacer(Modifier.height(10.dp))
            }
            PillButton(UiText.RefreshQrCode(), onClick = { savedNote = null; refreshKey++ })
            Spacer(Modifier.height(10.dp))
            Text(
                "手动输入 Cookie / sessionid",
                style = MaterialTheme.typography.bodyMedium,
                color = Qs.colors.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showCookieSheet = true }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
            savedNote?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
            }
        }
    }

    if (showCookieSheet) {
        QsGlasmioSheet(
            title = "粘贴 Cookie 或 sessionid",
            onDismissRequest = { showCookieSheet = false },
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = cookieInput,
                    onValueChange = { cookieInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("sessionid=...") },
                    minLines = 2,
                    maxLines = 4,
                )
                PillButton(
                    UiText.Done(),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val cleaned = cookieInput.trim()
                        if (cleaned.isNotEmpty()) {
                            showCookieSheet = false
                            completed = true
                            viewModel.completeQrLogin(cleaned, onLoggedIn)
                        }
                    },
                )
            }
        }
    }
}

@Composable
fun QishuiAccountScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenFeatures: () -> Unit = {},
    viewModel: QishuiViewModel = hiltViewModel(),
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    SettingsPage(
        title = UiText.Qishui(),
        contentPadding = contentPadding,
        onBack = onBack,
        actions = { backdrop ->
            GlassPillButton(backdrop, UiText.EnabledFeatures(), onClick = onOpenFeatures)
        },
    ) {
        SettingsGroup {
            SettingsRow(
                title = profile?.nickname ?: UiText.SignedIn(),
                value = profile?.uid?.let { "ID $it" },
                icon = R.drawable.ic_person,
                iconColor = Color(0xFF00B884),
                onClick = {},
            )
        }
        Spacer(Modifier.height(16.dp))
        SettingsGroup {
            SettingsRow(
                title = UiText.SignOut(),
                icon = R.drawable.ic_logout,
                iconColor = MaterialTheme.colorScheme.error,
                onClick = { viewModel.logout(onBack) },
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun encodeQishuiQr(content: String): Bitmap {
    val size = 512
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
        for (y in 0 until size) for (x in 0 until size) {
            setPixel(x, y, if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
        }
    }
}

private fun saveQishuiQr(context: Context, bitmap: Bitmap): Boolean = runCatching {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "QsMusic_Qishui_QR_${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/QsMusic")
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    context.contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: return false
    true
}.getOrDefault(false)
