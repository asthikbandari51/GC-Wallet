package com.giftvault.app.ui.components.glass

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * Computes whether a gift card is within 48 hours of expiring so it develops refractive frost aging.
 */
fun computeHoursUntilExpiry(expiryIso: String?): Long? {
    if (expiryIso.isNullOrBlank()) return null
    return try {
        val expDate = LocalDate.parse(expiryIso)
        ChronoUnit.HOURS.between(LocalDateTime.now(), expDate.atTime(23, 59))
    } catch (_: Exception) {
        null
    }
}

/**
 * Renders Living Liquid Glass "Patina & Frost" visual aging:
 * - Expiry Frost (<= 48h): Crystalline icy edge border + corner ice lattice strokes.
 * - Usage Iridescence: Gyroscope-reactive diagonal holographic sheen for active / frequent cards.
 */
@Composable
fun CardPatinaFrostOverlay(
    hoursUntilExpiry: Long? = null,
    iridescenceStrength: Float = 0f, // 0f..1f
    cornerRadius: Dp = 20.dp,
    showFrostPill: Boolean = true,
    modifier: Modifier = Modifier
) {
    val hasFrost = hoursUntilExpiry != null && hoursUntilExpiry in 0..48
    val showPatina = iridescenceStrength > 0.1f

    if (!hasFrost && !showPatina) return

    val tiltOffset by rememberGyroTiltOffset()

    Box(modifier = modifier.fillMaxSize()) {
        if (showPatina) {
            val alphaBoost = (iridescenceStrength * 0.22f).coerceIn(0.05f, 0.24f)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color(0xFF38BDF8).copy(alpha = alphaBoost),
                                Color(0xFFC084FC).copy(alpha = alphaBoost * 1.1f),
                                Color(0xFF34D399).copy(alpha = alphaBoost * 0.8f),
                                Color.Transparent
                            ),
                            start = Offset(tiltOffset.x * 12f, tiltOffset.y * 12f),
                            end = Offset(700f + tiltOffset.x * 14f, 450f + tiltOffset.y * 14f)
                        )
                    )
            )
        }

        if (hasFrost) {
            // Refractive frost border
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(
                        width = 1.8.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color(0xFFE0F2FE).copy(alpha = 0.92f),
                                Color(0xFF7DD3FC).copy(alpha = 0.55f),
                                Color(0xFFBAE6FD).copy(alpha = 0.85f)
                            )
                        ),
                        shape = RoundedCornerShape(cornerRadius)
                    )
            )

            // Crystalline corner frost fractals
            Canvas(modifier = Modifier.fillMaxSize()) {
                val frostColor = Color(0xFFE0F2FE).copy(alpha = 0.55f)
                val branchLen = size.minDimension * 0.16f
                // Top-left crystal veins
                drawLine(frostColor, Offset(0f, branchLen * 0.6f), Offset(branchLen * 0.8f, 0f), strokeWidth = 2f, cap = StrokeCap.Round)
                drawLine(frostColor, Offset(0f, branchLen * 1.1f), Offset(branchLen * 1.3f, 0f), strokeWidth = 1.4f, cap = StrokeCap.Round)
                // Bottom-right crystal veins
                drawLine(frostColor, Offset(size.width, size.height - branchLen * 0.7f), Offset(size.width - branchLen * 0.9f, size.height), strokeWidth = 2f, cap = StrokeCap.Round)
                drawLine(frostColor, Offset(size.width, size.height - branchLen * 1.2f), Offset(size.width - branchLen * 1.4f, size.height), strokeWidth = 1.4f, cap = StrokeCap.Round)
            }

            if (showFrostPill) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xCC0284C7),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                ) {
                    Text(
                        text = if (hoursUntilExpiry!! <= 1) "FROST • <1h LEFT" else "FROST • ${hoursUntilExpiry}h LEFT",
                        color = Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 9.sp,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}
