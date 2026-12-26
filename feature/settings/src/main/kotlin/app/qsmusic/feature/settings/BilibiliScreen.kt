package app.qsmusic.feature.settings

import app.qsmusic.core.designsystem.theme.QsText as Text
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.bilibili.BiliFavFolder
import app.qsmusic.core.data.bilibili.BiliFolderKind
import app.qsmusic.core.data.bilibili.BiliQrStatus
import app.qsmusic.core.data.bilibili.BiliUpEntry
import app.qsmusic.core.data.bilibili.BilibiliApi
import app.qsmusic.core.data.bilibili.BilibiliProfile
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.Artwork
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.component.GlassPillButton
import app.qsmusic.core.designsystem.component.OnScrollToTop
import app.qsmusic.core.designsystem.component.PillButton
import app.qsmusic.core.designsystem.component.QsSwitch
import app.qsmusic.core.designsystem.component.SettingsDivider
import app.qsmusic.core.designsystem.component.SettingsGroup
import app.qsmusic.core.designsystem.component.SettingsRow
import app.qsmusic.core.designsystem.component.SettingsSwitchRow
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.UiText
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import coil3.compose.AsyncImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

private val BiliPink = Color(0xFFFB7299)

// -------------------- ViewModel: Settings & Account --------------------

@HiltViewModel
class BilibiliSettingsViewModel @Inject constructor(
    private val bilibili: BilibiliApi,
    private val settingsRepo: SettingsRepository,
) : ViewModel() {
    val profile: StateFlow<BilibiliProfile?> = bilibili.profile
    val folders: StateFlow<List<BiliFavFolder>> = bilibili.folders
    val selectedFavIds: StateFlow<Set<String>> = bilibili.selectedFavIds
    val onlyUps: StateFlow<List<BiliUpEntry>> = bilibili.onlyUps
    val blockedUps: StateFlow<List<BiliUpEntry>> = bilibili.blockedUps
    val settings: StateFlow<AppSettings> = settingsRepo.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    fun setSponsorBlock(v: Boolean) = viewModelScope.launch { settingsRepo.setBiliSponsorBlock(v) }
    fun setReportHistory(v: Boolean) = viewModelScope.launch { settingsRepo.setBiliReportHistory(v) }

    private val _loadingFolders = MutableStateFlow(false)
    val loadingFolders: StateFlow<Boolean> = _loadingFolders.asStateFlow()

    fun refreshFolders() {
        if (!bilibili.loggedIn || _loadingFolders.value) return
        viewModelScope.launch {
            _loadingFolders.value = true
            runCatching { bilibili.loadFavFolders() }
            _loadingFolders.value = false
        }
    }

    fun toggleFolder(mediaId: String) = bilibili.toggleFavFolder(mediaId)

    fun addOnlyUids(raw: String): Int {
        val uids = parseUids(raw)
        if (uids.isEmpty()) return 0
        viewModelScope.launch { bilibili.addOnlyUids(uids) }
        return uids.size
    }

    fun removeOnlyUid(uid: Long) = bilibili.removeOnlyUid(uid)

    fun addBlockedUids(raw: String): Int {
        val uids = parseUids(raw)
        if (uids.isEmpty()) return 0
        viewModelScope.launch { bilibili.addBlockedUids(uids) }
        return uids.size
    }

    fun removeBlockedUid(uid: Long) = bilibili.removeBlockedUid(uid)

    fun logout() = bilibili.logout()

    private fun parseUids(raw: String): List<Long> =
        raw.split(Regex("[,，\\s;；]+"))
            .mapNotNull { it.trim().toLongOrNull() }
            .filter { it > 0L }
            .distinct()
}

// -------------------- Settings & Account Screen --------------------

@Composable
fun BilibiliSettingsScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenFeatures: () -> Unit,
    viewModel: BilibiliSettingsViewModel = hiltViewModel(),
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val selectedFavIds by viewModel.selectedFavIds.collectAsStateWithLifecycle()
    val onlyUps by viewModel.onlyUps.collectAsStateWithLifecycle()
    val blockedUps by viewModel.blockedUps.collectAsStateWithLifecycle()
    val loadingFolders by viewModel.loadingFolders.collectAsStateWithLifecycle()
    val appSettings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var onlyInput by remember { mutableStateOf("") }
    var blockedInput by remember { mutableStateOf("") }

    LaunchedEffect(profile?.uid) {
        if (profile != null) viewModel.refreshFolders()
    }

    SettingsPage(
        title = UiText.Bilibili(),
        contentPadding = contentPadding,
        onBack = onBack,
        actions = { backdrop ->
            GlassPillButton(backdrop, UiText.EnabledFeatures(), onOpenFeatures)
        },
    ) {
        // 1. Account
        SettingsGroup(title = UiText.Accounts()) {
            val p = profile
            if (p == null) {
                SettingsRow(
                    title = UiText.SignInTo(UiText.Bilibili()),
                    icon = R.drawable.ic_person,
                    onClick = onOpenLogin,
                )
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(Qs.colors.fill),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_person), null, tint = Qs.colors.tertiaryLabel, modifier = Modifier.size(26.dp))
                        p.avatarUrl?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            p.nickname,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Qs.colors.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "UID ${p.uid}" + if (p.isVip) " · " + UiText.BiliPlus() else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = Qs.colors.secondaryLabel,
                        )
                    }
                }
                SettingsDivider(withIcon = false)
                SettingsRow(
                    title = UiText.SignOut(),
                    icon = R.drawable.ic_logout,
                    destructive = true,
                    onClick = viewModel::logout,
                )
            }
        }

        // 2. Favorite folders, ToView & Seasons as playlists (when logged in)
        if (profile != null) {
            SettingsGroup(title = UiText.BiliShelf()) {
                if (loadingFolders && folders.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = BiliPink)
                    }
                } else if (folders.isEmpty()) {
                    SettingsRow(
                        title = UiText.BiliRefresh(),
                        icon = R.drawable.ic_library,
                        onClick = viewModel::refreshFolders,
                    )
                } else {
                    folders.forEachIndexed { idx, folder ->
                        if (idx > 0) SettingsDivider(withIcon = false)
                        val checked = folder.mediaId in selectedFavIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 54.dp)
                                .clickable { viewModel.toggleFolder(folder.mediaId) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Artwork(folder.coverUrl, size = 38.dp, corner = 8.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    folder.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Qs.colors.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val kindTag = when (folder.kind) {
                                    BiliFolderKind.ToView -> UiText.BilibiliToView()
                                    BiliFolderKind.Season -> UiText.Compilation()
                                    BiliFolderKind.Fav -> if (!folder.isCreated) UiText.BiliFollowing() else ""
                                }
                                Text(
                                    UiText.SongCount(folder.mediaCount) + if (kindTag.isNotEmpty()) " · $kindTag" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Qs.colors.secondaryLabel,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            QsSwitch(checked = checked)
                        }
                    }
                }
            }
        }

        // 3. Only-search UP UIDs (whitelist)
        SettingsGroup(title = UiText.BiliOnly()) {
            UidInputRow(
                value = onlyInput,
                placeholder = UiText.BiliIds(),
                onChange = { onlyInput = it },
                onAdd = {
                    val count = viewModel.addOnlyUids(onlyInput)
                    if (count > 0) onlyInput = ""
                    else app.qsmusic.core.model.PhoneNotices.show(UiText.BiliDigits(), app.qsmusic.core.model.PhoneNotices.Kind.Account)
                },
            )
            onlyUps.forEach { entry ->
                SettingsDivider(withIcon = false)
                UidEntryRow(entry = entry, onRemove = { viewModel.removeOnlyUid(entry.uid) })
            }
        }

        // 4. Blocked UP UIDs (blacklist)
        SettingsGroup(title = UiText.BiliBlock()) {
            UidInputRow(
                value = blockedInput,
                placeholder = UiText.BiliBlockedId(),
                onChange = { blockedInput = it },
                onAdd = {
                    val count = viewModel.addBlockedUids(blockedInput)
                    if (count > 0) blockedInput = ""
                    else app.qsmusic.core.model.PhoneNotices.show(UiText.BiliDigits(), app.qsmusic.core.model.PhoneNotices.Kind.Account)
                },
            )
            blockedUps.forEach { entry ->
                SettingsDivider(withIcon = false)
                UidEntryRow(entry = entry, onRemove = { viewModel.removeBlockedUid(entry.uid) })
            }
        }

        // 5. Playback enhancements
        SettingsGroup(title = UiText.BiliEnhance()) {
            SettingsSwitchRow(UiText.BiliSkip(), appSettings.biliSponsorBlock, viewModel::setSponsorBlock)
            if (profile != null) {
                SettingsDivider(withIcon = false)
                SettingsSwitchRow(UiText.BiliHistory(), appSettings.biliReportHistory, viewModel::setReportHistory)
            }
        }
    }
}

@Composable
private fun UidInputRow(
    value: String,
    placeholder: String,
    onChange: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val isDark = Qs.colors.isDark
    val fieldBg = if (isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7)
    val canAdd = value.isNotBlank()
    val btnBg by animateColorAsState(
        targetValue = if (canAdd) Qs.colors.action else fieldBg,
        animationSpec = tween(200),
        label = "uidAddBg",
    )
    val btnText by animateColorAsState(
        targetValue = if (canAdd) Qs.colors.onAction else Qs.colors.tertiaryLabel,
        animationSpec = tween(200),
        label = "uidAddText",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(42.dp)
                .clip(RoundedCornerShape(50))
                .background(fieldBg)
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    placeholder,
                    fontSize = 14.sp,
                    color = Qs.colors.secondaryLabel.copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                visualTransformation = app.qsmusic.core.designsystem.theme.inputFonts(),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, color = Qs.colors.label),
                cursorBrush = SolidColor(Qs.colors.action),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onAdd() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Box(
            modifier = Modifier
                .height(42.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(btnBg)
                .clickable(enabled = canAdd, onClick = onAdd)
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(UiText.BiliAdd(), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = btnText)
        }
    }
}

@Composable
private fun UidEntryRow(entry: BiliUpEntry, onRemove: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Qs.colors.selectedSurface),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_person),
                contentDescription = null,
                tint = Qs.colors.onSelected,
                modifier = Modifier.size(17.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                entry.name.ifBlank { "UID ${entry.uid}" },
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = Qs.colors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.name.isNotBlank()) {
                Text("UID ${entry.uid}", style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
            }
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = UiText.Delete(),
                tint = Qs.colors.tertiaryLabel,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

// -------------------- QR Code Login --------------------

data class BiliLoginState(
    val qrContent: String? = null,
    val status: String = UiText.GeneratingQrCode(),
    val loggedIn: Boolean = false,
)

@HiltViewModel
class BilibiliLoginViewModel @Inject constructor(
    private val bilibili: BilibiliApi,
) : ViewModel() {
    private val _state = MutableStateFlow(BiliLoginState())
    val state: StateFlow<BiliLoginState> = _state.asStateFlow()
    private var pollJob: Job? = null

    init { refresh() }

    fun refresh() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            _state.value = BiliLoginState(status = UiText.GeneratingQrCode())
            val qr = runCatching { bilibili.generateQrCode() }.getOrElse {
                _state.value = BiliLoginState(status = it.message ?: UiText.CouldnTLoadQrCode())
                return@launch
            }
            _state.value = BiliLoginState(qrContent = qr.url, status = UiText.ScanWithTheApp(UiText.Bilibili()))
            while (isActive) {
                delay(2_000)
                val s = runCatching { bilibili.pollQrCode(qr.qrcodeKey) }.getOrElse {
                    _state.value = _state.value.copy(status = it.message ?: UiText.NetworkError())
                    continue
                }
                when (s) {
                    BiliQrStatus.Waiting -> Unit
                    BiliQrStatus.Scanned -> _state.value = _state.value.copy(status = UiText.ScannedConfirmOnYourPhone())
                    BiliQrStatus.Expired -> {
                        _state.value = _state.value.copy(status = UiText.QrCodeExpiredRefreshToTryAgain())
                        break
                    }
                    BiliQrStatus.Confirmed -> {
                        _state.value = _state.value.copy(status = UiText.SignedInSuccessfully(), loggedIn = true)
                        break
                    }
                }
            }
        }
    }
}

@Composable
fun BilibiliLoginScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onLoggedIn: () -> Unit,
    viewModel: BilibiliLoginViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var savedNote by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.loggedIn) { if (state.loggedIn) onLoggedIn() }

    val bitmap = remember(state.qrContent) { state.qrContent?.let(::encodeBiliQr) }
    val scrollState = rememberScrollState()
    OnScrollToTop { scrollState.animateScrollTo(0) }

    GlassPage(
        onBack,
        contentPadding,
        title = UiText.Bilibili(),
        background = Qs.colors.background,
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
            Text(UiText.SignInTo(UiText.Bilibili()), style = MaterialTheme.typography.headlineMedium, color = Qs.colors.label)
            Spacer(Modifier.height(24.dp))
            Box(
                Modifier
                    .size(220.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White)
                    .padding(14.dp),
                contentAlignment = Alignment.Center,
            ) {
                bitmap?.let { Image(it.asImageBitmap(), UiText.QrCode(), Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.height(18.dp))
            Text(state.status, style = MaterialTheme.typography.bodyLarge, color = Qs.colors.secondaryLabel, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            if (bitmap != null) {
                PillButton(UiText.SaveQrCodeToGallery(), onClick = {
                    savedNote = if (saveBiliQr(context, bitmap)) UiText.SavedToGallery() else UiText.CouldnTSave()
                })
                Spacer(Modifier.height(10.dp))
            }
            PillButton(UiText.RefreshQrCode(), onClick = { savedNote = null; viewModel.refresh() })
            savedNote?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
            }
        }
    }
}

private fun encodeBiliQr(content: String): Bitmap {
    val size = 512
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
        for (y in 0 until size) for (x in 0 until size) {
            setPixel(x, y, if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
        }
    }
}

private fun saveBiliQr(context: Context, bitmap: Bitmap): Boolean = runCatching {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "QsMusic_Bilibili_QR_${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/QsMusic")
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    context.contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: return false
    true
}.getOrDefault(false)
