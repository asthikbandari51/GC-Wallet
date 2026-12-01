package com.giftvault.app.ui.transfer

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
    FOUNTAIN_TX("QR Stream TX"),
    FOUNTAIN_RX("QR Scan RX"),
    CHIRP_RX("Audio Chirp RX"),
    SHAMIR_RX("3-of-5 Shards")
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
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Air-Gapped Transfers",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Black,
                        color = tokens.textPrimary
                    )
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
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Segmented Liquid Glass Tab Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AirGapTab.entries.forEach { tab ->
                    val selected = uiState.selectedTab == tab
                    LiquidGlassChip(
                        selected = selected,
                        onClick = { viewModel.selectTab(tab) },
                        label = tab.label,
                        tokens = tokens,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            uiState.statusMessage?.let { msg ->
                Surface(shape = RoundedCornerShape(14.dp), color = Color(0x2210B981), modifier = Modifier.fillMaxWidth()) {
                    Text(msg, color = Color(0xFF10B981), fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
                }
            }
            uiState.error?.let { err ->
                Surface(shape = RoundedCornerShape(14.dp), color = Color(0x22EF4444), modifier = Modifier.fillMaxWidth()) {
                    Text(err, color = Color(0xFFEF4444), fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
                }
            }

            when (uiState.selectedTab) {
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
private fun FountainTxPanel(
    header: FountainCodeEngine.EncodedStreamHeader?,
    isProcessing: Boolean,
    onStartStream: (String) -> Unit,
    onStopStream: () -> Unit,
    tokens: LiquidGlassTokens
) {
    var password by remember { mutableStateOf("") }
    var fps by remember { mutableStateOf(7f) }
    var seed by remember { mutableStateOf(0) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(header, fps) {
        if (header != null) {
            seed = 0
            while (true) {
                val qrStr = FountainCodeEngine.generateDropletQr(header, seed)
                val old = qrBitmap
                qrBitmap = ShamirSecretSharing.renderQrBitmap(qrStr, 540)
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
            LiquidGlassCard(shape = RoundedCornerShape(22.dp), tokens = tokens, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Animated QR Fountain Stream (TX)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, color = tokens.textPrimary)
                    Text(
                        "Turns this screen into an animated stream of rateless Luby Transform (LT) QR packets. Point a second phone running GiftVault Pro at this screen to clone your encrypted wallet with zero radios.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Stream Encryption Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    LiquidGlassButton(
                        onClick = { onStartStream(password) },
                        text = if (isProcessing) "Encrypting Stream..." else "Start Fountain QR Stream",
                        icon = Icons.Rounded.QrCode2,
                        style = GlassButtonStyle.PRIMARY,
                        enabled = !isProcessing && password.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        tokens = tokens
                    )
                }
            }
        } else {
            LiquidGlassCard(shape = RoundedCornerShape(24.dp), tokens = tokens, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Streaming Droplet #$seed • ${header.totalBlocks} Source Blocks",
                        fontWeight = FontWeight.Bold,
                        color = tokens.primaryAccent
                    )
                    Surface(shape = RoundedCornerShape(18.dp), color = Color.White) {
                        qrBitmap?.let { bmp ->
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Fountain QR Packet",
                                modifier = Modifier
                                    .size(280.dp)
                                    .padding(12.dp)
                            )
                        }
                    }
                    Text("Speed: ${fps.toInt()} FPS", fontSize = 12.sp, color = tokens.textSecondary)
                    Slider(
                        value = fps,
                        onValueChange = { fps = it },
                        valueRange = 3f..12f,
                        steps = 8
                    )
                    LiquidGlassButton(
                        onClick = onStopStream,
                        text = "Stop Streaming",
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
            LiquidGlassCard(shape = RoundedCornerShape(22.dp), tokens = tokens, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Wallet Reconstructed!", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, color = Color(0xFF10B981))
                    Text("Enter the stream encryption password used on the sending phone:", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Backup Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    LiquidGlassButton(
                        onClick = { onRestoreWithPassword(password) },
                        text = "Decrypt & Restore Wallet",
                        style = GlassButtonStyle.PRIMARY,
                        modifier = Modifier.fillMaxWidth(),
                        tokens = tokens
                    )
                }
            }
        } else if (!hasCamPerm) {
            LiquidGlassButton(
                onClick = onRequestCam,
                text = "Grant Camera Permission to Scan QR Stream",
                style = GlassButtonStyle.PRIMARY,
                modifier = Modifier.fillMaxWidth(),
                tokens = tokens
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(24.dp))
            ) {
                CameraXAnalyzerPreview(
                    modifier = Modifier.fillMaxSize(),
                    onAnalyzeFrame = { imageProxy ->
                        try {
                            val text = decodeQrFromImageProxy(imageProxy, reader)
                            if (text != null) {
                                onFrameQr(text)
                            }
                        } finally {
                            imageProxy.close()
                        }
                    }
                )
            }
            LiquidGlassCard(shape = RoundedCornerShape(18.dp), tokens = tokens, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val frac = progress?.fraction ?: 0f
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = if (progress != null) "Blocks: ${progress.recoveredBlocks} / ${progress.totalBlocks} (${(frac * 100).toInt()}%)" else "Aim camera at Fountain QR stream...",
                            fontWeight = FontWeight.Bold,
                            color = tokens.textPrimary
                        )
                        if (progress != null) {
                            Text("Reset", color = tokens.primaryAccent, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { onReset() })
                        }
                    }
                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape))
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

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LiquidGlassCard(shape = RoundedCornerShape(22.dp), tokens = tokens, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Acoustic Chirp Receiver (Mic)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, color = tokens.textPrimary)
                Text(
                    "Listen for an incoming 2-second FSK audio chirp played from a nearby friend's GiftVault Share Sheet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Near-Ultrasonic Band (~18 kHz)", color = tokens.textPrimary, fontWeight = FontWeight.SemiBold)
                    Switch(checked = ultrasonic, onCheckedChange = { ultrasonic = it })
                }
                LiquidGlassButton(
                    onClick = { onStartListen(ultrasonic) },
                    text = if (isListening) "Listening on Mic (15s)..." else if (hasMicPerm) "Listen for Voucher Chirp" else "Grant Mic & Listen",
                    icon = Icons.Rounded.GraphicEq,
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
                    .clip(RoundedCornerShape(24.dp))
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
            }
        } else if (!reconstructedReady) {
            LiquidGlassButton(
                onClick = onRequestCam,
                text = "Grant Camera Access to Scan Paper Shards",
                style = GlassButtonStyle.PRIMARY,
                modifier = Modifier.fillMaxWidth(),
                tokens = tokens
            )
        }

        LiquidGlassCard(shape = RoundedCornerShape(20.dp), tokens = tokens, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Collected Shards (${collectedShards.size} / 3 needed)",
                        fontWeight = FontWeight.Bold,
                        color = tokens.textPrimary
                    )
                    if (collectedShards.isNotEmpty()) {
                        Text("Clear", color = tokens.primaryAccent, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { onReset() })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..5).forEach { idx ->
                        val hasIdx = collectedShards.any { it.index == idx }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (hasIdx) Color(0xFF10B981) else tokens.surfaceSubtle,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = if (hasIdx) "#$idx ✓" else "#$idx",
                                color = if (hasIdx) Color.White else tokens.textSecondary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(vertical = 8.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
                if (reconstructedReady) {
                    LiquidGlassButton(
                        onClick = onPickBackupFile,
                        text = "Select Paired .giftvault File to Unlock",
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
