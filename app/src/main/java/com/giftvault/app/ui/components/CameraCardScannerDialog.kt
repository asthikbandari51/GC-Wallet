package com.giftvault.app.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.giftvault.app.core.parser.BankCardOcrParser
import com.giftvault.app.core.parser.BankCardOcrResult
import com.giftvault.app.ui.components.glass.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.zxing.qrcode.QRCodeReader

enum class CameraScannerMode {
    BANK_CARD,
    GIFT_CARD
}

/**
 * In-app live CameraX + ML Kit OCR Card & Voucher Scanner modal.
 * Bypasses fragile OEM external camera app intents while still offering Photo & Gallery fallback.
 */
@OptIn(ExperimentalGetImage::class)
@Composable
fun CameraCardScannerDialog(
    mode: CameraScannerMode,
    onDismiss: () -> Unit,
    onBankCardDetected: (BankCardOcrResult) -> Unit = {},
    onGiftCardTextDetected: (String) -> Unit = {},
    onPickImageFallback: (Uri) -> Unit = {},
    tokens: LiquidGlassTokens = currentGlassTokens()
) {
    val context = LocalContext.current
    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPerm = granted
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            onPickImageFallback(uri)
            onDismiss()
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPerm) {
            permLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var lastAnalyzedMs by remember { mutableStateOf(0L) }
    var detectedBankCard by remember { mutableStateOf<BankCardOcrResult?>(null) }
    var detectedGiftRawText by remember { mutableStateOf<String?>(null) }
    var detectedQrOrBarcode by remember { mutableStateOf<String?>(null) }

    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    val qrReader = remember { QRCodeReader() }

    DisposableEffect(Unit) {
        onDispose {
            try {
                recognizer.close()
            } catch (_: Exception) {
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF040714))
        ) {
            if (hasCameraPerm) {
                CameraXAnalyzerPreview(
                    modifier = Modifier.fillMaxSize(),
                    onAnalyzeFrame = { imageProxy ->
                        val now = System.currentTimeMillis()
                        val mediaImage = imageProxy.image
                        if (mediaImage == null || now - lastAnalyzedMs < 240L) {
                            imageProxy.close()
                            return@CameraXAnalyzerPreview
                        }
                        lastAnalyzedMs = now

                        if (mode == CameraScannerMode.GIFT_CARD && detectedQrOrBarcode == null) {
                            decodeQrFromImageProxy(imageProxy, qrReader)?.let { qr ->
                                if (qr.isNotBlank()) detectedQrOrBarcode = qr
                            }
                        }

                        val rot = imageProxy.imageInfo.rotationDegrees
                        val inputImage = InputImage.fromMediaImage(mediaImage, rot)
                        recognizer.process(inputImage)
                            .addOnSuccessListener { visionText ->
                                val raw = visionText.text
                                if (raw.isNotBlank()) {
                                    if (mode == CameraScannerMode.BANK_CARD) {
                                        val parsed = BankCardOcrParser.parse(raw)
                                        if (parsed.isMeaningful) {
                                            val cur = detectedBankCard
                                            if (cur == null || parsed.confidence >= cur.confidence) {
                                                detectedBankCard = parsed
                                            }
                                        }
                                    } else {
                                        val combined = buildString {
                                            detectedQrOrBarcode?.let { append("Code: ").append(it).append('\n') }
                                            append(raw)
                                        }
                                        if (combined.length >= 6) {
                                            detectedGiftRawText = combined
                                        }
                                    }
                                }
                            }
                            .addOnCompleteListener {
                                imageProxy.close()
                            }
                    }
                )

                // Viewfinder Card Frame Guide
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val frameW = size.width * 0.86f
                    val frameH = if (mode == CameraScannerMode.BANK_CARD) frameW * 0.63f else frameW * 0.72f
                    val left = (size.width - frameW) / 2f
                    val top = (size.height - frameH) / 2.2f
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            if (detectedBankCard?.cardNumber?.isNotBlank() == true || detectedGiftRawText != null) {
                                listOf(Color(0xFF10B981), Color(0xFF34D399))
                            } else {
                                listOf(Color(0xFF818CF8), Color(0xFF38BDF8))
                            }
                        ),
                        topLeft = Offset(left, top),
                        size = Size(frameW, frameH),
                        cornerRadius = CornerRadius(32f, 32f),
                        style = Stroke(width = 5f)
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Rounded.PhotoCamera, contentDescription = null, tint = Color.White, modifier = Modifier.size(52.dp))
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "Camera Permission Needed",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Grant camera access to scan card digits offline on-device, or import an image from Gallery.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFA5B4FC)
                    )
                    Spacer(Modifier.height(16.dp))
                    LiquidGlassButton(
                        onClick = { permLauncher.launch(Manifest.permission.CAMERA) },
                        text = "Allow Camera",
                        icon = Icons.Rounded.CameraAlt,
                        style = GlassButtonStyle.PRIMARY,
                        tokens = tokens
                    )
                }
            }

            // Top Header Pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassIconButton(
                    onClick = onDismiss,
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close",
                    tint = Color.White,
                    size = 40.dp,
                    tokens = tokens
                )

                LiquidGlassSurface(
                    shape = RoundedCornerShape(999.dp),
                    surfaceBrush = Brush.horizontalGradient(listOf(Color(0xD90F172A), Color(0xD91E1B4B))),
                    borderBrush = tokens.activeBorderGradient,
                    tokens = tokens
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.DocumentScanner, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (mode == CameraScannerMode.BANK_CARD) "Scan Physical Bank Card" else "Scan Gift Card / Voucher",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }

                LiquidGlassIconButton(
                    onClick = { galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    icon = Icons.Rounded.Image,
                    contentDescription = "Gallery",
                    tint = Color.White,
                    size = 40.dp,
                    tokens = tokens
                )
            }

            // Bottom Live Result Card
            LiquidGlassSurface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                surfaceBrush = Brush.verticalGradient(listOf(Color(0xEA0F172A), Color(0xF5080B1A))),
                borderBrush = tokens.activeBorderGradient,
                borderWidth = 1.2.dp,
                tokens = tokens,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (mode == CameraScannerMode.BANK_CARD) {
                        val card = detectedBankCard
                        if (card != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Card Details Locked", color = Color(0xFF34D399), fontWeight = FontWeight.Black, fontSize = 14.sp)
                                card.network?.let { net ->
                                    Surface(shape = RoundedCornerShape(8.dp), color = Color(0x336366F1)) {
                                        Text(
                                            text = net.displayName,
                                            color = Color(0xFFC7D2FE),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                            if (card.cardNumber.isNotBlank()) {
                                Text(
                                    text = card.cardNumber.chunked(4).joinToString(" "),
                                    color = Color.White,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 18.sp,
                                    letterSpacing = 1.5.sp
                                )
                            }
                            val meta = listOfNotNull(
                                card.bankName.takeIf { it.isNotBlank() },
                                if (card.expiryMonth.isNotBlank() && card.expiryYear.isNotBlank()) {
                                    "Exp ${card.expiryMonth}/${card.expiryYear.takeLast(2)}"
                                } else null,
                                card.cardholderName.takeIf { it.isNotBlank() }
                            ).joinToString(" • ")
                            if (meta.isNotBlank()) {
                                Text(meta, color = Color(0xFFCBD5E1), fontSize = 12.sp)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                LiquidGlassButton(
                                    onClick = { detectedBankCard = null },
                                    text = "Rescan",
                                    style = GlassButtonStyle.SECONDARY,
                                    modifier = Modifier.weight(0.42f),
                                    tokens = tokens
                                )
                                LiquidGlassButton(
                                    onClick = {
                                        onBankCardDetected(card)
                                        onDismiss()
                                    },
                                    text = "Use Card Details",
                                    icon = Icons.Rounded.Check,
                                    style = GlassButtonStyle.PRIMARY,
                                    modifier = Modifier.weight(0.58f),
                                    tokens = tokens
                                )
                            }
                        } else {
                            Text(
                                "Align the card inside the frame in good light. 100% offline ML recognition.",
                                color = Color(0xFFCBD5E1),
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        val txt = detectedGiftRawText
                        if (txt != null) {
                            Text("Voucher Text Captured", color = Color(0xFF34D399), fontWeight = FontWeight.Black, fontSize = 14.sp)
                            Text(
                                text = txt.lines().take(3).joinToString(" • "),
                                color = Color.White,
                                fontSize = 12.sp,
                                maxLines = 2
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                LiquidGlassButton(
                                    onClick = {
                                        detectedGiftRawText = null
                                        detectedQrOrBarcode = null
                                    },
                                    text = "Rescan",
                                    style = GlassButtonStyle.SECONDARY,
                                    modifier = Modifier.weight(0.4f),
                                    tokens = tokens
                                )
                                LiquidGlassButton(
                                    onClick = {
                                        onGiftCardTextDetected(txt)
                                        onDismiss()
                                    },
                                    text = "Extract Fields",
                                    icon = Icons.Rounded.AutoAwesome,
                                    style = GlassButtonStyle.PRIMARY,
                                    modifier = Modifier.weight(0.6f),
                                    tokens = tokens
                                )
                            }
                        } else {
                            Text(
                                "Point at voucher screenshot, receipt, code, or QR. Tap Gallery icon at top right to import a photo.",
                                color = Color(0xFFCBD5E1),
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
