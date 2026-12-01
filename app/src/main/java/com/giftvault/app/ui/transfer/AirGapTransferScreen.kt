package com.giftvault.app.ui.transfer

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.giftvault.app.core.backup.BackupManager
import com.giftvault.app.core.backup.RestoreManager
import com.giftvault.app.core.haptics.CardHapticProfile
import com.giftvault.app.core.haptics.CardHapticsManager
import com.giftvault.app.core.security.ShamirSecretSharing
import com.giftvault.app.core.sharing.BurnerCardManager
import com.giftvault.app.core.sharing.BurnerCardPayload
import com.giftvault.app.core.templates.TemplateRegistry
import com.giftvault.app.core.theme.ThemeManager
import com.giftvault.app.core.transfer.AcousticChirpEngine
import com.giftvault.app.core.transfer.ChirpVoucherPayload
import com.giftvault.app.core.transfer.FountainCodeEngine
import com.giftvault.app.data.repository.CardRepository
import com.giftvault.app.domain.model.CardStatus
import com.giftvault.app.domain.model.GiftCard
import com.giftvault.app.ui.components.BurnerViewerDialog
import com.giftvault.app.ui.components.CameraXAnalyzerPreview
import com.giftvault.app.ui.components.decodeQrFromImageProxy
import com.giftvault.app.ui.components.glass.*
import com.google.zxing.qrcode.QRCodeReader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

enum class AirGapTab(val label: String) {
    FOUNTAIN_TX("Send QR"),
    FOUNTAIN_RX("Scan QR"),
    CHIRP_RX("Sound"),
    SHAMIR_RX("Key Shards")
}

data class AirGapUiState(
    val selectedTab: AirGapTab = AirGapTab.FOUNTAIN_TX,
    val statusMessage: String? = null,
    val error: String? = null,
    val isProcessing: Boolean = false,
    // Fountain TX
    val fountainHeader: FountainCodeEngine.EncodedStreamHeader? = null,
    // Fountain RX
    val fountainProgress: FountainCodeEngine.FountainProgress? = null,
    val recoveredEncryptedBytes: ByteArray? = null,
    // Acoustic Chirp RX
    val isListeningChirp: Boolean = false,
    val decodedChirpVoucher: ChirpVoucherPayload? = null,
    // Shamir RX
    val collectedShards: List<ShamirSecretSharing.SecretShard> = emptyList(),
    val reconstructedMasterKey: ByteArray? = null,
    // Burner RX
    val scannedBurnerPayload: BurnerCardPayload? = null
)

@HiltViewModel
class AirGapTransferViewModel @Inject constructor(
    private val backupManager: BackupManager,
    private val restoreManager: RestoreManager,
    private val cardRepository: CardRepository,
    val themeManager: ThemeManager,
    val hapticsManager: CardHapticsManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(AirGapUiState())
    val uiState = _uiState.asStateFlow()

    private val fountainDecoder = FountainCodeEngine.Decoder()

    fun selectTab(tab: AirGapTab) {
        _uiState.update { it.copy(selectedTab = tab, error = null, statusMessage = null) }
    }

    fun prepareFountainStream(password: String) {
        if (password.isBlank()) {
            _uiState.update { it.copy(error = "Enter a password to encrypt the QR stream") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, error = null) }
            try {
                val encBytes = backupManager.createEncryptedBackupBytes(password)
                val header = FountainCodeEngine.prepareStream(encBytes)
                hapticsManager.performCardHaptic(CardHapticProfile.GLASS_CLINK)
                _uiState.update { it.copy(isProcessing = false, fountainHeader = header) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isProcessing = false, error = e.message) }
            }
        }
    }

    fun stopFountainStream() {
        _uiState.update { it.copy(fountainHeader = null) }
    }

    fun ingestFountainQr(qrText: String) {
        if (qrText.startsWith("GVBURN1:")) {
            BurnerCardManager.decodeBurnerToken(qrText)?.let { payload ->
                hapticsManager.performCardHaptic(CardHapticProfile.PAPER_SNAP)
                _uiState.update { it.copy(scannedBurnerPayload = payload) }
                return
            }
        }
        val progress = fountainDecoder.ingestQrFrame(qrText) ?: return
        if (progress.isComplete && progress.rawBytes != null) {
            hapticsManager.performCardHaptic(CardHapticProfile.GLASS_CLINK)
            _uiState.update {
                it.copy(
                    fountainProgress = progress,
                    recoveredEncryptedBytes = progress.rawBytes,
                    statusMessage = "100% of QR blocks reconstructed! Enter password to restore."
                )
            }
        } else {
            _uiState.update { it.copy(fountainProgress = progress) }
        }
    }

    fun restoreRecoveredFountainBytes(password: String) {
        val bytes = _uiState.value.recoveredEncryptedBytes ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, error = null) }
            val result = restoreManager.importEncryptedBytes(password, bytes)
            _uiState.update {
                it.copy(
                    isProcessing = false,
                    recoveredEncryptedBytes = if (result.isSuccess) null else bytes,
                    statusMessage = if (result.isSuccess) "Restored ${result.getOrNull()} cards via Fountain QR!" else null,
                    error = result.exceptionOrNull()?.message
                )
            }
        }
    }

    fun resetFountainDecoder() {
        fountainDecoder.reset()
        _uiState.update { it.copy(fountainProgress = null, recoveredEncryptedBytes = null, statusMessage = null, error = null) }
    }

    fun startListeningChirp(ultrasonic: Boolean) {
        if (_uiState.value.isListeningChirp) return
        viewModelScope.launch {
            _uiState.update { it.copy(isListeningChirp = true, decodedChirpVoucher = null, error = null, statusMessage = null) }
            val result = AcousticChirpEngine.listenForChirp(ultrasonic = ultrasonic, timeoutMs = 15000L)
            if (result != null) {
                hapticsManager.performCardHaptic(CardHapticProfile.PAPER_SNAP)
                _uiState.update { it.copy(isListeningChirp = false, decodedChirpVoucher = result) }
            } else {
                _uiState.update { it.copy(isListeningChirp = false, error = "No chirp detected within 15 seconds. Hold devices closer and retry.") }
            }
        }
    }

    fun saveChirpVoucherToVault(payload: ChirpVoucherPayload) {
        viewModelScope.launch {
            val matched = TemplateRegistry.getTemplateForMerchant(payload.m)
            val cat = TemplateRegistry.getCategoryForMerchant(payload.m)
            val expiry = payload.e?.let {
                try { LocalDate.parse(it) } catch (_: Exception) { null }
            }
            val card = GiftCard(
                id = UUID.randomUUID().toString(),
                merchantName = payload.m,
                templateKey = matched?.templateKey ?: TemplateRegistry.getFallbackTemplate(cat).templateKey,
                cardNumber = payload.c,
                pin = payload.p,
                balance = payload.b,
                initialValue = payload.b,
                currency = "INR",
                expiryDate = expiry,
                category = cat,
                notes = "Received via offline Acoustic Chirp",
                status = CardStatus.ACTIVE,
                isFavorite = false,
                linkedCardId = null,
                createdAt = Instant.now(),
                updatedAt = Instant.now()
            )
            cardRepository.addCard(card)
            hapticsManager.performCardHaptic(CardHapticProfile.GLASS_CLINK)
            _uiState.update { it.copy(decodedChirpVoucher = null, statusMessage = "Saved '${payload.m}' voucher to Vault!") }
        }
    }

    fun ingestShamirShardQr(qrText: String) {
        val shard = ShamirSecretSharing.parseShardQr(qrText) ?: return
        val current = _uiState.value.collectedShards
        if (current.any { it.index == shard.index && it.digestHex == shard.digestHex }) return

        // Reset if user starts scanning a different shard set
        val nextList = if (current.isNotEmpty() && current.first().digestHex != shard.digestHex) {
            listOf(shard)
        } else {
            current + shard
        }

        hapticsManager.performCardHaptic(CardHapticProfile.PAPER_SNAP)

        val threshold = shard.threshold
        if (nextList.size >= threshold) {
            try {
                val masterKey = ShamirSecretSharing.reconstructSecret(nextList)
                val embedded = nextList.firstNotNullOfOrNull { it.embeddedPayload }
                if (embedded != null) {
                    viewModelScope.launch {
                        val res = restoreManager.importWithMasterKeyBytes(masterKey, embedded)
                        _uiState.update {
                            it.copy(
                                collectedShards = nextList,
                                reconstructedMasterKey = masterKey,
                                statusMessage = if (res.isSuccess) "3-of-5 Shards Verified! Restored ${res.getOrNull()} cards directly." else null,
                                error = res.exceptionOrNull()?.message
                            )
                        }
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            collectedShards = nextList,
                            reconstructedMasterKey = masterKey,
                            statusMessage = "Master Key reconstructed! Select your .giftvault file below to unlock."
                        )
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(collectedShards = nextList, error = e.message) }
            }
        } else {
            _uiState.update { it.copy(collectedShards = nextList, error = null) }
        }
    }

    fun unlockBackupWithReconstructedKey(uri: Uri) {
        val key = _uiState.value.reconstructedMasterKey ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, error = null) }
            val res = restoreManager.importWithMasterKey(key, uri)
            _uiState.update {
                it.copy(
                    isProcessing = false,
                    statusMessage = if (res.isSuccess) "Restored ${res.getOrNull()} cards using 3-of-5 Paper Shards!" else null,
                    error = res.exceptionOrNull()?.message
                )
            }
        }
    }

    fun resetShamir() {
        _uiState.update { it.copy(collectedShards = emptyList(), reconstructedMasterKey = null, error = null, statusMessage = null) }
    }

    fun dismissBurnerDialog() {
        _uiState.update { it.copy(scannedBurnerPayload = null) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AirGapTransferScreen(
    onNavigateBack: () -> Unit,
    initialTabIndex: Int = 0,
    viewModel: AirGapTransferViewModel = hiltViewModel(),
    tokens: LiquidGlassTokens = currentGlassTokens()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(initialTabIndex) {
        AirGapTab.entries.getOrNull(initialTabIndex)?.let { viewModel.selectTab(it) }
    }

    var hasCamPerm by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val camLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamPerm = it }

    var hasMicPerm by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasMicPerm = granted
        if (granted) viewModel.startListeningChirp(ultrasonic = true)
    }

    val shamirFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.unlockBackupWithReconstructedKey(it) }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "Air-Gapped Hub",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Black,
                            color = tokens.textPrimary
                        )
                        Text(
                            "Zero Wi-Fi • Zero Bluetooth • Optical & Acoustic",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.textSecondary
                        )
                    }
                },
                navigationIcon = {
                    LiquidGlassIconButton(
                        onClick = onNavigateBack,
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        size = 38.dp,
                        iconSize = 20.dp,
                        tokens = tokens,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Sliding iOS / ColorOS Segmented Capsule Switcher
            AirGapSegmentedBar(
                selectedTab = uiState.selectedTab,
                onSelect = { viewModel.selectTab(it) },
                tokens = tokens
            )

            AnimatedVisibility(visible = uiState.statusMessage != null) {
                uiState.statusMessage?.let { msg ->
                    LiquidGlassSurface(
                        shape = RoundedCornerShape(16.dp),
                        surfaceBrush = Brush.horizontalGradient(listOf(Color(0x2810B981), Color(0x1834D399))),
                        borderBrush = Brush.linearGradient(listOf(Color(0x8810B981), Color(0x4434D399))),
                        borderWidth = 1.dp,
                        tokens = tokens,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color(0xFF10B981), modifier = Modifier.size(18.dp))
                            Text(msg, color = Color(0xFF10B981), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            }

            AnimatedVisibility(visible = uiState.error != null) {
                uiState.error?.let { err ->
                    LiquidGlassSurface(
                        shape = RoundedCornerShape(16.dp),
                        surfaceBrush = Brush.horizontalGradient(listOf(Color(0x28EF4444), Color(0x18F87171))),
                        borderBrush = Brush.linearGradient(listOf(Color(0x88EF4444), Color(0x44F87171))),
                        borderWidth = 1.dp,
                        tokens = tokens,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = Color(0xFFEF4444), modifier = Modifier.size(18.dp))
                            Text(err, color = Color(0xFFEF4444), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                    }
                }
            }

            AnimatedContent(
                targetState = uiState.selectedTab,
                transitionSpec = {
                    val forward = targetState.ordinal >= initialState.ordinal
                    (slideInHorizontally(animationSpec = tween(260)) { w -> if (forward) w / 4 else -w / 4 } + fadeIn(tween(220)))
                        .togetherWith(
                            slideOutHorizontally(animationSpec = tween(220)) { w -> if (forward) -w / 4 else w / 4 } + fadeOut(tween(180))
                        )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                label = "airgap_tab_content"
            ) { currentTab ->
                when (currentTab) {
                    AirGapTab.FOUNTAIN_TX -> {
                        FountainTxPanel(
                            header = uiState.fountainHeader,
                            isProcessing = uiState.isProcessing,
                            onStartStream = { viewModel.prepareFountainStream(it) },
                            onStopStream = { viewModel.stopFountainStream() },
                            tokens = tokens
                        )
                    }

                    AirGapTab.FOUNTAIN_RX -> {
                        FountainRxPanel(
                            hasCamPerm = hasCamPerm,
                            onRequestCam = { camLauncher.launch(Manifest.permission.CAMERA) },
                            progress = uiState.fountainProgress,
                            recoveredReady = uiState.recoveredEncryptedBytes != null,
                            onFrameQr = { viewModel.ingestFountainQr(it) },
                            onRestoreWithPassword = { viewModel.restoreRecoveredFountainBytes(it) },
                            onReset = { viewModel.resetFountainDecoder() },
                            tokens = tokens
                        )
                    }

                    AirGapTab.CHIRP_RX -> {
                        ChirpRxPanel(
                            hasMicPerm = hasMicPerm,
                            isListening = uiState.isListeningChirp,
                            decodedVoucher = uiState.decodedChirpVoucher,
                            onStartListen = { ultrasonic ->
                                if (!hasMicPerm) {
                                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    viewModel.startListeningChirp(ultrasonic)
                                }
                            },
                            onSaveVoucher = { viewModel.saveChirpVoucherToVault(it) },
                            tokens = tokens
                        )
                    }

                    AirGapTab.SHAMIR_RX -> {
                        ShamirRecoveryPanel(
                            hasCamPerm = hasCamPerm,
                            onRequestCam = { camLauncher.launch(Manifest.permission.CAMERA) },
                            collectedShards = uiState.collectedShards,
                            reconstructedReady = uiState.reconstructedMasterKey != null,
                            onShardQr = { viewModel.ingestShamirShardQr(it) },
                            onPickBackupFile = { shamirFileLauncher.launch(arrayOf("*/*")) },
                            onReset = { viewModel.resetShamir() },
                            tokens = tokens
                        )
                    }
                }
            }
        }
    }

    uiState.scannedBurnerPayload?.let { payload ->
        BurnerViewerDialog(
            payload = payload,
            themeManager = viewModel.themeManager,
            onDismiss = { viewModel.dismissBurnerDialog() },
            tokens = tokens
        )
    }
}

@Composable
private fun AirGapSegmentedBar(
    selectedTab: AirGapTab,
    onSelect: (AirGapTab) -> Unit,
    tokens: LiquidGlassTokens
) {
    val tabs = AirGapTab.entries
    val selectedIdx = tabs.indexOf(selectedTab).coerceAtLeast(0)

    LiquidGlassSurface(
        shape = RoundedCornerShape(22.dp),
        surfaceBrush = tokens.surfaceGradient,
        borderBrush = tokens.borderGradient,
        borderWidth = 1.dp,
        tokens = tokens,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp)
        ) {
            val slotW = maxWidth / tabs.size
            val offsetX by animateDpAsState(
                targetValue = slotW * selectedIdx,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
                label = "airgap_capsule_offset"
            )

            Box(
                modifier = Modifier
                    .offset(x = offsetX)
                    .width(slotW)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                tokens.primaryAccent.copy(alpha = 0.25f),
                                tokens.primaryAccent.copy(alpha = 0.14f)
                            )
                        )
                    )
                    .border(1.dp, tokens.activeBorderGradient, RoundedCornerShape(18.dp))
            )

            Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                tabs.forEach { tab ->
                    val isSel = tab == selectedTab
                    val tint by animateColorAsState(
                        targetValue = if (isSel) tokens.primaryAccent else tokens.textSecondary,
                        animationSpec = tween(180),
                        label = "airgap_tab_tint"
                    )
                    val icon = when (tab) {
                        AirGapTab.FOUNTAIN_TX -> Icons.Rounded.QrCode2
                        AirGapTab.FOUNTAIN_RX -> Icons.Rounded.QrCodeScanner
                        AirGapTab.CHIRP_RX -> Icons.Rounded.GraphicEq
                        AirGapTab.SHAMIR_RX -> Icons.Rounded.Key
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onSelect(tab) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
                        Text(
                            text = tab.label,
                            fontSize = 10.sp,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            color = tint,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FountainTxPanel(
    header: FountainCodeEngine.EncodedStreamHeader?,
    isProcessing: Boolean,
    onStartStream: (String) -> Unit,
    onStopStream: () -> Unit,
    tokens: LiquidGlassTokens
) {
    val context = LocalContext.current
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var fps by remember { mutableStateOf(7f) }
    var boostBrightness by remember { mutableStateOf(true) }
    var seed by remember { mutableStateOf(0) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }

    // Boost screen brightness during optical streaming and restore on exit
    DisposableEffect(header != null && boostBrightness) {
        val window = (context as? Activity)?.window
        val lp = window?.attributes
        val prevBrightness = lp?.screenBrightness ?: -1f
        if (header != null && boostBrightness && lp != null) {
            lp.screenBrightness = 1.0f
            window.attributes = lp
        }
        onDispose {
            if (window != null && lp != null) {
                lp.screenBrightness = prevBrightness
                window.attributes = lp
            }
        }
    }

    LaunchedEffect(header, fps) {
        if (header != null) {
            seed = 0
            while (true) {
                val qrStr = FountainCodeEngine.generateDropletQr(header, seed)
                val old = qrBitmap
                qrBitmap = ShamirSecretSharing.renderQrBitmap(qrStr, 580)
                old?.recycle()
                seed++
                delay((1000f / fps).toLong().coerceAtLeast(80L))
            }
        } else {
            qrBitmap?.recycle()
            qrBitmap = null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            qrBitmap?.recycle()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (header == null) {
            LiquidGlassCard(shape = RoundedCornerShape(24.dp), tokens = tokens, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(tokens.primaryAccent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = tokens.primaryAccent, modifier = Modifier.size(24.dp))
                        }
                        Column {
                            Text("Optical Wallet Transfer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, color = tokens.textPrimary)
                            Text("Luby Transform Fountain Stream", style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary)
                        }
                    }

                    Text(
                        "Broadcast your entire AES-256 encrypted vault as animated QR droplets. The receiving phone reconstructs 100% of cards even if frames drop.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Stream Transfer Password") },
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "Toggle password"
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    LiquidGlassButton(
                        onClick = { onStartStream(password) },
                        text = if (isProcessing) "Encrypting Vault..." else "Generate Optical Stream",
                        icon = Icons.Rounded.PlayArrow,
                        style = GlassButtonStyle.PRIMARY,
                        enabled = !isProcessing && password.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        tokens = tokens
                    )
                }
            }
        } else {
            LiquidGlassCard(shape = RoundedCornerShape(26.dp), borderBrush = tokens.activeBorderGradient, tokens = tokens, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(shape = RoundedCornerShape(999.dp), color = Color(0x2210B981)) {
                            Text(
                                text = "● LIVE STREAM • Droplet #$seed",
                                color = Color(0xFF10B981),
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Text(
                            text = "${header.totalBlocks} Blocks",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = tokens.textSecondary
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = Color.White,
                        shadowElevation = 6.dp
                    ) {
                        qrBitmap?.let { bmp ->
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Fountain QR Packet",
                                modifier = Modifier
                                    .size(276.dp)
                                    .padding(14.dp)
                            )
                        }
                    }

                    // Clean 3-preset Speed Selector Pills
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(4f to "Calm 4fps", 7f to "Balanced 7fps", 10f to "Turbo 10fps").forEach { (preset, label) ->
                            LiquidGlassChip(
                                selected = fps == preset,
                                onClick = { fps = preset },
                                label = label,
                                tokens = tokens,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.BrightnessHigh, contentDescription = null, tint = tokens.primaryAccent, modifier = Modifier.size(16.dp))
                            Text("Auto Max Brightness", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = tokens.textPrimary)
                        }
                        Switch(checked = boostBrightness, onCheckedChange = { boostBrightness = it })
                    }

                    LiquidGlassButton(
                        onClick = onStopStream,
                        text = "Stop Optical Stream",
                        icon = Icons.Rounded.Stop,
                        style = GlassButtonStyle.SECONDARY,
                        modifier = Modifier.fillMaxWidth(),
                        tokens = tokens
                    )
                }
            }
        }
    }
}

@Composable
private fun FountainRxPanel(
    hasCamPerm: Boolean,
    onRequestCam: () -> Unit,
    progress: FountainCodeEngine.FountainProgress?,
    recoveredReady: Boolean,
    onFrameQr: (String) -> Unit,
    onRestoreWithPassword: (String) -> Unit,
    onReset: () -> Unit,
    tokens: LiquidGlassTokens
) {
    var password by remember { mutableStateOf("") }
    val reader = remember { QRCodeReader() }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (recoveredReady) {
            LiquidGlassCard(shape = RoundedCornerShape(24.dp), borderBrush = tokens.activeBorderGradient, tokens = tokens, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Verified, contentDescription = null, tint = Color(0xFF10B981), modifier = Modifier.size(28.dp))
                        Text("100% Vault Reconstructed!", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, color = Color(0xFF10B981))
                    }
                    Text("Enter the stream transfer password used on the sending device:", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Transfer Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    LiquidGlassButton(
                        onClick = { onRestoreWithPassword(password) },
                        text = "Decrypt & Merge Wallet",
                        icon = Icons.Rounded.LockOpen,
                        style = GlassButtonStyle.PRIMARY,
                        modifier = Modifier.fillMaxWidth(),
                        tokens = tokens
                    )
                }
            }
        } else if (!hasCamPerm) {
            LiquidGlassCard(shape = RoundedCornerShape(24.dp), tokens = tokens, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = tokens.primaryAccent, modifier = Modifier.size(44.dp))
                    Text("Camera Needed for Optical Scan", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = tokens.textPrimary)
                    Text("Point camera at a device playing a GiftVault Fountain QR stream or Burner QR.", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary, textAlign = TextAlign.Center)
                    LiquidGlassButton(
                        onClick = onRequestCam,
                        text = "Allow Camera Access",
                        icon = Icons.Rounded.PhotoCamera,
                        style = GlassButtonStyle.PRIMARY,
                        modifier = Modifier.fillMaxWidth(),
                        tokens = tokens
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(26.dp))
            ) {
                CameraXAnalyzerPreview(
                    modifier = Modifier.fillMaxSize(),
                    onAnalyzeFrame = { imageProxy ->
                        try {
                            decodeQrFromImageProxy(imageProxy, reader)?.let { onFrameQr(it) }
                        } finally {
                            imageProxy.close()
                        }
                    }
                )
                ScannerCornerBrackets(modifier = Modifier.fillMaxSize())
            }

            LiquidGlassCard(shape = RoundedCornerShape(20.dp), tokens = tokens, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val frac = progress?.fraction ?: 0f
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (progress != null) "Blocks: ${progress.recoveredBlocks} / ${progress.totalBlocks} (${(frac * 100).toInt()}%)" else "Aim at Fountain QR or Burner Pass...",
                            fontWeight = FontWeight.Bold,
                            color = tokens.textPrimary,
                            fontSize = 13.sp
                        )
                        if (progress != null) {
                            Text("Reset", color = tokens.primaryAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.clickable { onReset() })
                        }
                    }
                    LinearProgressIndicator(
                        progress = { frac },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(CircleShape),
                        color = tokens.primaryAccent,
                        trackColor = tokens.surfaceSubtle
                    )
                }
            }
        }
    }
}

@Composable
private fun ChirpRxPanel(
    hasMicPerm: Boolean,
    isListening: Boolean,
    decodedVoucher: ChirpVoucherPayload?,
    onStartListen: (Boolean) -> Unit,
    onSaveVoucher: (ChirpVoucherPayload) -> Unit,
    tokens: LiquidGlassTokens
) {
    var ultrasonic by remember { mutableStateOf(true) }
    val pulseTransition = rememberInfiniteTransition(label = "acoustic_radar")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(animation = tween(1100, easing = LinearEasing), repeatMode = RepeatMode.Restart),
        label = "pulse_scale"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LiquidGlassCard(shape = RoundedCornerShape(24.dp), tokens = tokens, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(modifier = Modifier.size(90.dp), contentAlignment = Alignment.Center) {
                    if (isListening) {
                        Box(
                            modifier = Modifier
                                .size(82.dp)
                                .scale(pulseScale)
                                .clip(CircleShape)
                                .background(tokens.primaryAccent.copy(alpha = 0.16f))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(tokens.primaryAccent.copy(alpha = if (isListening) 0.28f else 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = tokens.primaryAccent, modifier = Modifier.size(28.dp))
                    }
                }

                Text("Acoustic Sound Beam", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, color = tokens.textPrimary)
                Text(
                    "Decode a 2-second encrypted audio chirp beamed over speaker/mic from a nearby phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary,
                    textAlign = TextAlign.Center
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    LiquidGlassChip(
                        selected = ultrasonic,
                        onClick = { ultrasonic = true },
                        label = "Near-Ultrasonic (18kHz)",
                        tokens = tokens,
                        modifier = Modifier.weight(1f)
                    )
                    LiquidGlassChip(
                        selected = !ultrasonic,
                        onClick = { ultrasonic = false },
                        label = "Audible Band",
                        tokens = tokens,
                        modifier = Modifier.weight(1f)
                    )
                }

                LiquidGlassButton(
                    onClick = { onStartListen(ultrasonic) },
                    text = if (isListening) "Listening on Mic (15s)..." else if (hasMicPerm) "Listen for Sound Beam" else "Grant Mic & Listen",
                    icon = Icons.Rounded.Mic,
                    style = GlassButtonStyle.PRIMARY,
                    enabled = !isListening,
                    modifier = Modifier.fillMaxWidth(),
                    tokens = tokens
                )
            }
        }

        decodedVoucher?.let { voucher ->
            LiquidGlassCard(shape = RoundedCornerShape(22.dp), borderBrush = tokens.activeBorderGradient, tokens = tokens, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Voucher Decoded!", fontWeight = FontWeight.Black, color = Color(0xFF10B981))
                    Text("${voucher.m} • INR ${voucher.b}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = tokens.textPrimary)
                    Text("Code: ${voucher.c}", color = tokens.textSecondary)
                    voucher.p?.let { Text("PIN: $it", color = tokens.textSecondary) }
                    LiquidGlassButton(
                        onClick = { onSaveVoucher(voucher) },
                        text = "Save Voucher to Vault",
                        icon = Icons.Rounded.Check,
                        style = GlassButtonStyle.PRIMARY,
                        modifier = Modifier.fillMaxWidth(),
                        tokens = tokens
                    )
                }
            }
        }
    }
}

@Composable
private fun ShamirRecoveryPanel(
    hasCamPerm: Boolean,
    onRequestCam: () -> Unit,
    collectedShards: List<ShamirSecretSharing.SecretShard>,
    reconstructedReady: Boolean,
    onShardQr: (String) -> Unit,
    onPickBackupFile: () -> Unit,
    onReset: () -> Unit,
    tokens: LiquidGlassTokens
) {
    val reader = remember { QRCodeReader() }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!reconstructedReady && hasCamPerm) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(26.dp))
            ) {
                CameraXAnalyzerPreview(
                    modifier = Modifier.fillMaxSize(),
                    onAnalyzeFrame = { imageProxy ->
                        try {
                            decodeQrFromImageProxy(imageProxy, reader)?.let { onShardQr(it) }
                        } finally {
                            imageProxy.close()
                        }
                    }
                )
                ScannerCornerBrackets(modifier = Modifier.fillMaxSize())
            }
        } else if (!reconstructedReady) {
            LiquidGlassCard(shape = RoundedCornerShape(24.dp), tokens = tokens, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.Key, contentDescription = null, tint = tokens.primaryAccent, modifier = Modifier.size(40.dp))
                    Text("3-of-5 Shamir Paper Key Recovery", fontWeight = FontWeight.Bold, color = tokens.textPrimary)
                    LiquidGlassButton(
                        onClick = onRequestCam,
                        text = "Allow Camera to Scan Key Shards",
                        icon = Icons.Rounded.PhotoCamera,
                        style = GlassButtonStyle.PRIMARY,
                        modifier = Modifier.fillMaxWidth(),
                        tokens = tokens
                    )
                }
            }
        }

        LiquidGlassCard(shape = RoundedCornerShape(22.dp), tokens = tokens, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Key Shards Scanned (${collectedShards.size} / 3 required)",
                        fontWeight = FontWeight.Bold,
                        color = tokens.textPrimary,
                        fontSize = 13.sp
                    )
                    if (collectedShards.isNotEmpty()) {
                        Text("Clear", color = tokens.primaryAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.clickable { onReset() })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..5).forEach { idx ->
                        val hasIdx = collectedShards.any { it.index == idx }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (hasIdx) Color(0xFF10B981) else tokens.surfaceSubtle),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (hasIdx) "#$idx ✓" else "#$idx",
                                color = if (hasIdx) Color.White else tokens.textSecondary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
                if (reconstructedReady) {
                    LiquidGlassButton(
                        onClick = onPickBackupFile,
                        text = "Select Paired .giftvault Backup File",
                        icon = Icons.Rounded.FolderOpen,
                        style = GlassButtonStyle.PRIMARY,
                        modifier = Modifier.fillMaxWidth(),
                        tokens = tokens
                    )
                }
            }
        }
    }
}

@Composable
private fun ScannerCornerBrackets(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val len = size.minDimension * 0.12f
        val boxW = size.width * 0.72f
        val boxH = size.height * 0.62f
        val left = (size.width - boxW) / 2f
        val top = (size.height - boxH) / 2f
        val right = left + boxW
        val bottom = top + boxH
        val stroke = Stroke(width = 7f)
        val color = Color(0xFF38BDF8)

        val corners = Path().apply {
            moveTo(left, top + len); lineTo(left, top); lineTo(left + len, top)
            moveTo(right - len, top); lineTo(right, top); lineTo(right, top + len)
            moveTo(left, bottom - len); lineTo(left, bottom); lineTo(left + len, bottom)
            moveTo(right - len, bottom); lineTo(right, bottom); lineTo(right, bottom - len)
        }
        drawPath(path = corners, color = color, style = stroke)
    }
}

