package app.qsmusic.feature.settings

import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import app.qsmusic.core.data.kugou.KugouApi
import app.qsmusic.core.data.kugou.KugouQrStatus
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.component.GlassPillButton
import app.qsmusic.core.designsystem.component.OnScrollToTop
import app.qsmusic.core.designsystem.component.PillButton
import app.qsmusic.core.designsystem.theme.Qs
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

data class KugouLoginState(
    val qrContent: String? = null,
    val status: String = UiText.GeneratingQrCode(),
    val loggedIn: Boolean = false,
)

@HiltViewModel
class KugouLoginViewModel @Inject constructor(
    private val kugou: KugouApi,
) : ViewModel() {
    private val _state = MutableStateFlow(KugouLoginState())
    val state: StateFlow<KugouLoginState> = _state
    private var pollJob: Job? = null

    init { refresh() }

    fun refresh() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            _state.value = KugouLoginState(status = UiText.GeneratingQrCode())
            val (key, url) = runCatching { kugou.createQrKey() }.getOrElse {
                _state.value = KugouLoginState(status = it.message ?: UiText.CouldnTLoadQrCode())
                return@launch
            }
            _state.value = KugouLoginState(qrContent = url, status = UiText.ScanWithTheApp(UiText.KugouMusic()))
            while (isActive) {
                delay(2_000)
                when (val s = runCatching { kugou.checkQr(key) }.getOrElse { KugouQrStatus.Waiting }) {
                    KugouQrStatus.Waiting -> Unit
                    KugouQrStatus.Scanned -> _state.value = _state.value.copy(status = UiText.ScannedConfirmOnYourPhone())
                    KugouQrStatus.Expired -> {
                        _state.value = _state.value.copy(status = UiText.QrCodeExpiredRefreshToTryAgain())
                        break
                    }
                    is KugouQrStatus.Success -> {
                        _state.value = _state.value.copy(status = UiText.SignedInSuccessfully(), loggedIn = true)
                        break
                    }
                    is KugouQrStatus.Failed -> {
                        _state.value = _state.value.copy(status = s.message)
                        break
                    }
                }
            }
        }
    }
}

@Composable
fun KugouLoginScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onLoggedIn: () -> Unit,
    onOpenFeatures: () -> Unit = {},
    viewModel: KugouLoginViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val qr = remember(state.qrContent) { state.qrContent?.let(::kugouQrBitmap) }
    var saved by remember(state.qrContent) { mutableStateOf<String?>(null) }
    LaunchedEffect(state.loggedIn) { if (state.loggedIn) onLoggedIn() }

    GlassPage(
        onBack = onBack,
        contentPadding = contentPadding,
        actions = { backdrop -> GlassPillButton(backdrop, UiText.EnabledFeatures(), onOpenFeatures) },
    ) { padding ->
        val scrollState = rememberScrollState()
        OnScrollToTop { scrollState.animateScrollTo(0) }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(UiText.SignInTo(UiText.KugouMusic()), style = MaterialTheme.typography.headlineMedium, color = Qs.colors.label)
            Spacer(Modifier.height(24.dp))
            Box(
                Modifier
                    .size(240.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                qr?.let { Image(it.asImageBitmap(), contentDescription = UiText.QrCode(), modifier = Modifier.size(220.dp)) }
            }
            Spacer(Modifier.height(16.dp))
            Text(state.status, style = MaterialTheme.typography.bodyLarge, color = Qs.colors.label, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                qr?.let { bmp -> PillButton(UiText.SaveQrCodeToGallery(), { saved = saveKugouQrToGallery(context, bmp) }) }
                PillButton(UiText.RefreshQrCode(), viewModel::refresh)
                saved?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel) }
            }
        }
    }
}

private fun kugouQrBitmap(content: String, size: Int = 720): Bitmap {
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val pixels = IntArray(size * size) { i ->
        if (matrix[i % size, i / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

private fun saveKugouQrToGallery(context: Context, bitmap: Bitmap): String {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "qsmusic_kugou_login_${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/QsMusic")
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return UiText.CouldnTSave()
    return runCatching {
        context.contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        UiText.SavedToGallery() + " · Pictures/QsMusic"
    }.getOrElse { UiText.CouldnTSave() }
}
