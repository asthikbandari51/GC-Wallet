package com.giftvault.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.giftvault.app.core.security.ShamirSecretSharing
import com.giftvault.app.core.sharing.BurnerCardManager
import com.giftvault.app.core.sharing.BurnerCardPayload
import com.giftvault.app.core.theme.ThemeManager
import com.giftvault.app.ui.components.glass.*
import kotlinx.coroutines.delay

/**
 * Dialog shown to SENDER when generating a Time-Bombed Burner QR Code.
 */
@Composable
fun BurnerQrShareDialog(
    payload: BurnerCardPayload,
    tokenString: String,
    onDismiss: () -> Unit,
    tokens: LiquidGlassTokens = currentGlassTokens()
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val qrBitmap = remember(tokenString) { ShamirSecretSharing.renderQrBitmap(tokenString, 560) }

    DisposableEffect(qrBitmap) {
        onDispose { qrBitmap.recycle() }
    }

    LiquidGlassDialog(
        onDismissRequest = onDismiss,
        title = "Burner Card QR (15m / 1-View)",
        tokens = tokens,
        confirmButton = {
            LiquidGlassButton(
                onClick = {
                    clipboardManager.setText(AnnotatedString(tokenString))
                    Toast.makeText(context, "Burner token copied!", Toast.LENGTH_SHORT).show()
                },
                text = "Copy Token",
                icon = Icons.Rounded.ContentCopy,
                style = GlassButtonStyle.PRIMARY,
                tokens = tokens
            )
        },
        dismissButton = {
            LiquidGlassButton(
                onClick = onDismiss,
                text = "Close",
                style = GlassButtonStyle.SUBTLE,
                tokens = tokens
            )
        }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Have your friend scan this QR inside GiftVault Pro. It opens in a self-destructing viewer that permanently burns after 1 view or 15 minutes.",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary,
                textAlign = TextAlign.Center
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.White
            ) {
                Image(
                    bitmap = qrBitmap.asImageBitmap(),
                    contentDescription = "Burner Card QR",
                    modifier = Modifier
                        .size(220.dp)
                        .padding(12.dp)
                )
            }
            Text(
                text = "${payload.merchant} • ${payload.currency} ${String.format("%.0f", payload.balance)}",
                fontWeight = FontWeight.Bold,
                color = tokens.primaryAccent
            )
        }
    }
}

/**
 * Dialog shown to RECIPIENT when opening a GVBURN1:... token inside GiftVault Pro.
 * Automatically burns the card permanently after viewing or when the 15:00 countdown hits zero.
 */
@Composable
fun BurnerViewerDialog(
    payload: BurnerCardPayload,
    themeManager: ThemeManager,
    onDismiss: () -> Unit,
    tokens: LiquidGlassTokens = currentGlassTokens()
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    var alreadyBurned by remember(payload.id) { mutableStateOf(themeManager.isBurnerTokenBurned(payload.id)) }
    var remainingMs by remember(payload.id) { mutableStateOf((payload.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)) }

    LaunchedEffect(payload.id) {
        if (!alreadyBurned) {
            while (remainingMs > 0L) {
                delay(1000L)
                remainingMs = (payload.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)
            }
            themeManager.markBurnerTokenBurned(payload.id)
            alreadyBurned = true
        }
    }

    val isDestroyed = alreadyBurned || remainingMs <= 0L
    val mins = (remainingMs / 60_000L).toInt()
    val secs = ((remainingMs % 60_000L) / 1000L).toInt()

    LiquidGlassDialog(
        onDismissRequest = {
            themeManager.markBurnerTokenBurned(payload.id)
            onDismiss()
        },
        title = "Burner Voucher Pass",
        tokens = tokens,
        confirmButton = {
            LiquidGlassButton(
                onClick = {
                    themeManager.markBurnerTokenBurned(payload.id)
                    alreadyBurned = true
                    onDismiss()
                },
                text = if (isDestroyed) "Close" else "Burn & Close",
                icon = Icons.Rounded.LocalFireDepartment,
                style = GlassButtonStyle.PRIMARY,
                tokens = tokens
            )
        }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xFFEF4444).copy(alpha = 0.16f)
            ) {
                Text(
                    text = if (isDestroyed) "SHREDDED • BURNED" else "SELF-DESTRUCTS IN %02d:%02d".format(mins, secs),
                    color = Color(0xFFEF4444),
                    fontWeight = FontWeight.Black,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }

            Text(
                text = payload.merchant,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                color = tokens.textPrimary
            )
            Text(
                text = "Shared offline by ${payload.sharedBy} • 1-View Ephemeral Pass",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (tokens.isDark) Color(0xFF0F172A) else Color(0xFFF1F5F9))
                    .padding(16.dp)
                    .then(if (isDestroyed) Modifier.blur(22.dp) else Modifier),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (isDestroyed) "XXXX XXXX XXXX" else payload.cardNumber.chunked(4).joinToString(" "),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Black,
                        fontSize = 18.sp,
                        color = tokens.textPrimary
                    )
                    if (!payload.pin.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (isDestroyed) "PIN: XXXX" else "PIN: ${payload.pin}",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = tokens.primaryAccent
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${payload.currency} ${String.format("%.2f", payload.balance)}",
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF10B981)
                    )
                }
            }

            if (!isDestroyed) {
                LiquidGlassButton(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(payload.cardNumber))
                        Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
                    },
                    text = "Copy Card Code",
                    icon = Icons.Rounded.ContentCopy,
                    style = GlassButtonStyle.SECONDARY,
                    modifier = Modifier.fillMaxWidth(),
                    tokens = tokens
                )
            } else {
                Text(
                    text = "This one-view voucher has been burned permanently.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFEF4444),
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
