package com.giftvault.app.ui.ar

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Rect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.giftvault.app.core.database.dao.PerkQuotaDao
import com.giftvault.app.core.database.entity.PerkType
import com.giftvault.app.core.rupay.PnbCardBenefitSummary
import com.giftvault.app.core.rupay.RupayBenefitTracker
import com.giftvault.app.data.repository.BankCardRepository
import com.giftvault.app.domain.model.BankCard
import com.giftvault.app.ui.components.CameraXAnalyzerPreview
import com.giftvault.app.ui.components.SpendProgressRing
import com.giftvault.app.ui.components.glass.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import kotlin.math.roundToInt

data class ArDetectedCardOverlay(
    val bankCard: BankCard,
    val normalizedRect: NormalizedBox, // 0..1 screen space
    val remainingLoungeVisits: Int,
    val perksSummaryText: String
)

data class NormalizedBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

@HiltViewModel
class ArCardXRayViewModel @Inject constructor(
    bankCardRepository: BankCardRepository,
    rupayBenefitTracker: RupayBenefitTracker,
    perkQuotaDao: PerkQuotaDao
) : ViewModel() {

    val bankCards = bankCardRepository.getAllBankCards()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val benefitSummaries = rupayBenefitTracker.benefitSummaries
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val quotas = perkQuotaDao.getAllQuotas()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}

@OptIn(ExperimentalGetImage::class)
@Composable
fun ArCardXRayScreen(
    onNavigateBack: () -> Unit,
    onNavigateToManageCards: () -> Unit,
    viewModel: ArCardXRayViewModel = hiltViewModel(),
    tokens: LiquidGlassTokens = currentGlassTokens()
) {
    val context = LocalContext.current
    val bankCards by viewModel.bankCards.collectAsState()
    val summaries by viewModel.benefitSummaries.collectAsState()
    val quotas by viewModel.quotas.collectAsState()

    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPerm = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPerm) permLauncher.launch(Manifest.permission.CAMERA)
    }

    var detectedOverlays by remember { mutableStateOf<List<ArDetectedCardOverlay>>(emptyList()) }
    var selectedCard by remember { mutableStateOf<BankCard?>(null) }
    var lastAnalyzedMs by remember { mutableStateOf(0L) }
    var previewSize by remember { mutableStateOf(IntSize(1, 1)) }

    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    DisposableEffect(Unit) {
        onDispose { recognizer.close() }
    }

    Scaffold(
        containerColor = Color.Black
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .onSizeChanged { previewSize = it }
        ) {
            if (hasCameraPerm) {
                CameraXAnalyzerPreview(
                    modifier = Modifier.fillMaxSize(),
                    onAnalyzeFrame = { imageProxy ->
                        val now = System.currentTimeMillis()
                        val mediaImage = imageProxy.image
                        if (mediaImage == null || now - lastAnalyzedMs < 220L || bankCards.isEmpty()) {
                            imageProxy.close()
                            return@CameraXAnalyzerPreview
                        }
                        lastAnalyzedMs = now
                        val rot = imageProxy.imageInfo.rotationDegrees
                        val imgW = if (rot == 90 || rot == 270) imageProxy.height else imageProxy.width
                        val imgH = if (rot == 90 || rot == 270) imageProxy.width else imageProxy.height
                        val inputImage = InputImage.fromMediaImage(mediaImage, rot)

                        recognizer.process(inputImage)
                            .addOnSuccessListener { visionText ->
                                val matches = ArrayList<ArDetectedCardOverlay>()
                                val seenIds = HashSet<Long>()
                                val fourDigitRegex = Regex("\\b\\d{4}\\b")

                                for (block in visionText.textBlocks) {
                                    val txt = block.text
                                    val digitGroups = fourDigitRegex.findAll(txt).map { it.value }.toList()
                                    val matchedCard = bankCards.find { card ->
                                        val last4 = card.lastFourDigits
                                        (last4.length == 4 && digitGroups.contains(last4)) ||
                                            (card.bankName.isNotBlank() && txt.contains(card.bankName, true) && digitGroups.any { it == last4 })
                                    }
                                    if (matchedCard != null && seenIds.add(matchedCard.id)) {
                                        val box = block.boundingBox ?: Rect(0, 0, imgW / 2, imgH / 3)
                                        val norm = NormalizedBox(
                                            left = (box.left.toFloat() / imgW.coerceAtLeast(1)).coerceIn(0.04f, 0.72f),
                                            top = (box.top.toFloat() / imgH.coerceAtLeast(1)).coerceIn(0.12f, 0.72f),
                                            right = (box.right.toFloat() / imgW.coerceAtLeast(1)).coerceIn(0.25f, 0.96f),
                                            bottom = (box.bottom.toFloat() / imgH.coerceAtLeast(1)).coerceIn(0.25f, 0.88f)
                                        )
                                        val cardQuotas = quotas.filter { it.cardId == matchedCard.id && it.perkType == PerkType.LOUNGE_DOMESTIC.name }
                                        val remLounges = cardQuotas.sumOf { (it.totalEntitlement - it.usedCount).coerceAtLeast(0) }
                                        val summary = summaries.find { it.card.id == matchedCard.id }
                                        val perksTxt = if (summary != null) {
                                            "${summary.claimedCount}/${summary.totalCount} Q-Perks • ₹${summary.totalClaimedValue.toInt()} secured"
                                        } else {
                                            "${matchedCard.network.displayName} ${matchedCard.tier.displayName}"
                                        }
                                        matches.add(
                                            ArDetectedCardOverlay(
                                                bankCard = matchedCard,
                                                normalizedRect = norm,
                                                remainingLoungeVisits = remLounges,
                                                perksSummaryText = perksTxt
                                            )
                                        )
                                    }
                                }
                                detectedOverlays = matches
                            }
                            .addOnCompleteListener {
                                imageProxy.close()
                            }
                    }
                )

                // AR Target Reticle Canvas
                Canvas(modifier = Modifier.fillMaxSize()) {
                    detectedOverlays.forEach { overlay ->
                        val l = overlay.normalizedRect.left * size.width
                        val t = overlay.normalizedRect.top * size.height
                        val w = ((overlay.normalizedRect.right - overlay.normalizedRect.left) * size.width).coerceAtLeast(180f)
                        val h = ((overlay.normalizedRect.bottom - overlay.normalizedRect.top) * size.height).coerceAtLeast(90f)
                        drawRoundRect(
                            brush = Brush.linearGradient(listOf(Color(0xFF818CF8), Color(0xFF34D399))),
                            topLeft = Offset(l, t),
                            size = Size(w, h),
                            cornerRadius = CornerRadius(24f, 24f),
                            style = Stroke(width = 5f)
                        )
                    }
                }

                // Floating Anchored Liquid Glass AR HUD Badges
                detectedOverlays.forEach { overlay ->
                    val xPx = (overlay.normalizedRect.left * previewSize.width).roundToInt().coerceIn(24, (previewSize.width - 540).coerceAtLeast(24))
                    val yPx = ((overlay.normalizedRect.top * previewSize.height) - 180f).roundToInt().coerceIn(160, (previewSize.height - 260).coerceAtLeast(160))

                    LiquidGlassSurface(
                        shape = RoundedCornerShape(20.dp),
                        elevation = 12.dp,
                        surfaceBrush = Brush.verticalGradient(
                            listOf(Color(0xE6141936), Color(0xD90B0E22))
                        ),
                        borderBrush = tokens.activeBorderGradient,
                        borderWidth = 1.5.dp,
                        modifier = Modifier
                            .offset { IntOffset(xPx, yPx) }
                            .widthIn(min = 230.dp, max = 290.dp)
                            .clickable { selectedCard = overlay.bankCard },
                        tokens = tokens
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (overlay.bankCard.hasSpendTarget) {
                                SpendProgressRing(
                                    currentSpend = overlay.bankCard.currentQuarterSpend,
                                    targetSpend = overlay.bankCard.quarterlySpendTarget,
                                    size = 44.dp,
                                    strokeWidth = 4.dp,
                                    tokens = tokens
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF4F46E5)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.CreditCard, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${overlay.bankCard.cardNickname} ••${overlay.bankCard.lastFourDigits}",
                                    color = Color.White,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = overlay.perksSummaryText,
                                    color = Color(0xFF34D399),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                                Text(
                                    text = "Lounge Visits Left: ${overlay.remainingLoungeVisits}",
                                    color = Color(0xFFA5B4FC),
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = null, tint = Color.White, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("Camera Permission Needed for AR Card X-Ray", color = Color.White, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    LiquidGlassButton(
                        onClick = { permLauncher.launch(Manifest.permission.CAMERA) },
                        text = "Grant Camera Access",
                        style = GlassButtonStyle.PRIMARY,
                        tokens = tokens
                    )
                }
            }

            // Top HUD Overlay
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassIconButton(
                    onClick = onNavigateBack,
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White,
                    size = 40.dp,
                    tokens = tokens
                )

                LiquidGlassSurface(
                    shape = RoundedCornerShape(999.dp),
                    surfaceBrush = Brush.horizontalGradient(listOf(Color(0xCC0F172A), Color(0xCC1E1B4B))),
                    borderBrush = tokens.activeBorderGradient,
                    tokens = tokens
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.ViewInAr, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (detectedOverlays.isEmpty()) "Point camera at physical card digits" else "${detectedOverlays.size} Card(s) Locked",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }

    selectedCard?.let { card ->
        LiquidGlassDialog(
            onDismissRequest = { selectedCard = null },
            title = card.cardNickname,
            tokens = tokens,
            confirmButton = {
                LiquidGlassButton(
                    onClick = {
                        selectedCard = null
                        onNavigateToManageCards()
                    },
                    text = "Open in Card Vault",
                    style = GlassButtonStyle.PRIMARY,
                    tokens = tokens
                )
            },
            dismissButton = {
                LiquidGlassButton(
                    onClick = { selectedCard = null },
                    text = "Close",
                    style = GlassButtonStyle.SUBTLE,
                    tokens = tokens
                )
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${card.bankName} • ${card.network.displayName} ${card.tier.displayName}", color = tokens.textPrimary, fontWeight = FontWeight.Bold)
                Text("Card Ending: •••• ${card.lastFourDigits}", color = tokens.textSecondary)
                if (card.hasSpendTarget) {
                    Text(
                        "Quarterly Spend: ₹${card.currentQuarterSpend.toInt()} / ₹${card.quarterlySpendTarget.toInt()} (${card.quarterlyPercentage}%)",
                        color = tokens.primaryAccent,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
