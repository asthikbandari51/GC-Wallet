package com.giftvault.app.core.sharing

import android.content.Context
import android.content.Intent
import android.graphics.*
import android.net.Uri
import androidx.core.content.FileProvider
import com.giftvault.app.core.templates.TemplateRegistry
import com.giftvault.app.core.theme.ThemeManager
import com.giftvault.app.domain.model.BankCard
import com.giftvault.app.domain.model.GiftCard
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

enum class ShareMode {
    TRUSTED_UNMASKED,
    VISUAL_CARD,
    BURNER_QR,
    BURNER_HTML,
    ACOUSTIC_CHIRP
}

enum class BankCardShareMode {
    MASKED_TEXT,
    FULL_TEXT,
    VISUAL_CARD
}

@Singleton
class ShareManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val themeManager: ThemeManager? = null
) {

    private fun resolveUserName(): String {
        themeManager?.userName?.value?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        val prefs = context.getSharedPreferences("giftvault_prefs", Context.MODE_PRIVATE)
        val savedName = prefs.getString("user_name", null)?.trim()
        if (!savedName.isNullOrBlank() && !savedName.equals("User", ignoreCase = true)) {
            return savedName
        }
        return "User"
    }

    fun shareCard(card: GiftCard, mode: ShareMode = ShareMode.TRUSTED_UNMASKED) {
        if (mode == ShareMode.VISUAL_CARD) {
            shareAsCardImage(card)
            return
        }
        if (mode == ShareMode.BURNER_HTML) {
            val payload = BurnerCardManager.createBurnerPayload(card, resolveUserName())
            BurnerCardManager.shareBurnerHtmlPass(context, payload)
            return
        }

        val userName = resolveUserName()
        val pinText = if (!card.pin.isNullOrBlank()) "\nPIN: ${card.pin}" else ""
        val expiryText = if (card.expiryDate != null) "\nExpiry Date: ${card.expiryDate}" else ""
        val notesText = if (!card.notes.isNullOrBlank()) "\nNotes: ${card.notes}" else ""

        val shareText = "\uD83C\uDF81 GIFT CARD DETAILS \uD83C\uDF81\n" +
            "Merchant: ${card.merchantName}\n" +
            "Card Code: ${card.cardNumber}$pinText\n" +
            "Balance: ${card.currency} ${String.format("%.2f", card.balance)}$expiryText$notesText\n\n" +
            "Redeem directly in-store or online!\n" +
            "GV shared by \"$userName\""

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Gift card voucher for \"${card.merchantName}\"")
            putExtra(Intent.EXTRA_TEXT, shareText)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(
            Intent.createChooser(intent, "Share Gift Card").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    private fun shareAsCardImage(card: GiftCard) {
        try {
            val width = 1080
            val height = 680
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            // Load brand template PNG as background
            val templateManifest = TemplateRegistry.getTemplate(card.templateKey)
            val isLight = templateManifest?.isLightTemplate ?: false
            val resId = context.resources.getIdentifier(
                card.templateKey, "drawable", context.packageName
            )

            if (resId != 0) {
                val bgBitmap = BitmapFactory.decodeResource(context.resources, resId)
                if (bgBitmap != null) {
                    val bgPaint = Paint().apply { isAntiAlias = true; isFilterBitmap = true }
                    canvas.drawBitmap(
                        bgBitmap,
                        Rect(0, 0, bgBitmap.width, bgBitmap.height),
                        Rect(0, 0, width, height),
                        bgPaint
                    )
                    bgBitmap.recycle()
                }
            } else {
                // Fallback gradient for unknown templates
                val gradPaint = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(
                        0f, 0f, width.toFloat(), height.toFloat(),
                        Color.parseColor("#4A00E0"), Color.parseColor("#8E2DE2"),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRoundRect(
                    RectF(0f, 0f, width.toFloat(), height.toFloat()),
                    40f, 40f, gradPaint
                )
            }

            // High contrast text colors without any grey bottom overlay!
            val textColor = if (isLight) Color.parseColor("#111111") else Color.WHITE
            val subTextColor = if (isLight) Color.parseColor("#333333") else Color.parseColor("#E2E8F0")

            val paint = Paint().apply {
                isAntiAlias = true
                if (!isLight) {
                    setShadowLayer(8f, 0f, 2f, Color.parseColor("#CC000000"))
                } else {
                    setShadowLayer(4f, 0f, 1f, Color.parseColor("#44FFFFFF"))
                }
            }

            // ── Card Code (center, full unmasked) ──
            paint.color = textColor
            paint.textSize = 50f
            paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            val formattedCode = card.cardNumber.chunked(4).joinToString(" ")
            val codeWidth = paint.measureText(formattedCode)

            // Gentle rounded badge pill behind card code for maximum readability
            val pillPaint = Paint().apply {
                isAntiAlias = true
                color = if (isLight) Color.parseColor("#D9FFFFFF") else Color.parseColor("#8C000000")
            }
            val pillPaddingH = 32f
            val pillPaddingV = 16f
            val codeY = height * 0.52f
            val pillRect = RectF(
                (width - codeWidth) / 2f - pillPaddingH,
                codeY - 45f - pillPaddingV,
                (width + codeWidth) / 2f + pillPaddingH,
                codeY + 15f + pillPaddingV
            )
            canvas.drawRoundRect(pillRect, 20f, 20f, pillPaint)
            canvas.drawText(formattedCode, (width - codeWidth) / 2f, codeY, paint)

            // ── PIN ──
            if (!card.pin.isNullOrBlank()) {
                paint.textSize = 30f
                paint.color = subTextColor
                val pinStr = "PIN: ${card.pin}"
                val pinWidth = paint.measureText(pinStr)
                canvas.drawText(pinStr, (width - pinWidth) / 2f, height * 0.64f, paint)
            }

            // ── Balance (bottom left) ──
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            paint.textSize = 24f
            paint.color = subTextColor
            canvas.drawText("BALANCE", 60f, height * 0.82f, paint)
            paint.textSize = 46f
            paint.color = textColor
            canvas.drawText(
                "${card.currency} ${String.format("%.2f", card.balance)}",
                60f, height * 0.91f, paint
            )

            // ── Expiry (bottom right) ──
            if (card.expiryDate != null) {
                paint.textSize = 24f
                paint.color = subTextColor
                val vtLabel = "VALID THRU"
                canvas.drawText(vtLabel, width - 60f - paint.measureText(vtLabel), height * 0.82f, paint)
                paint.textSize = 36f
                paint.color = textColor
                val expStr = card.expiryDate.toString()
                canvas.drawText(expStr, width - 60f - paint.measureText(expStr), height * 0.91f, paint)
            }

            // ── Merchant Name (only for generic/other template) ──
            if (card.templateKey == "other" || card.templateKey.isBlank() || card.templateKey.endsWith("_other")) {
                paint.textSize = 46f
                paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                paint.color = textColor
                canvas.drawText(card.merchantName.uppercase(), 60f, 80f, paint)
            }

            // ── GIFT CARD badge (top right) ──
            paint.textSize = 24f
            paint.color = subTextColor
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            val badge = "GIFT CARD"
            canvas.drawText(badge, width - 60f - paint.measureText(badge), 50f, paint)

            // ── Watermark with User Attribution ──
            val userName = resolveUserName()
            paint.textSize = 22f
            paint.color = subTextColor
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            val watermark = "GV shared by \"$userName\""
            canvas.drawText(watermark, (width - paint.measureText(watermark)) / 2f, height - 20f, paint)

            // Save PNG and share
            val sharesDir = File(context.cacheDir, "shares").apply { if (!exists()) mkdirs() }
            val shareFile = File(sharesDir, "giftcard_${card.id}.png")
            FileOutputStream(shareFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            bitmap.recycle()

            val imageUri: Uri = FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", shareFile
            )

            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, imageUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(
                Intent.createChooser(shareIntent, "Share Gift Card Image").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        } catch (e: Exception) {
            // Fallback to plain text share
            shareCard(card, ShareMode.TRUSTED_UNMASKED)
        }
    }

    /**
     * Shares a Bank Card cleanly with privacy-first defaults (CVV excluded unless explicitly enabled).
     */
    fun shareBankCard(
        card: BankCard,
        mode: BankCardShareMode = BankCardShareMode.MASKED_TEXT,
        includeExpiry: Boolean = true,
        includeFullNumber: Boolean = false,
        includeCvv: Boolean = false
    ) {
        if (mode == BankCardShareMode.VISUAL_CARD) {
            shareBankCardImage(card, unmaskPan = includeFullNumber, includeExpiry = includeExpiry)
            return
        }

        val userName = resolveUserName()
        val displayPan = if (mode == BankCardShareMode.FULL_TEXT && includeFullNumber) {
            card.cardNumber.chunked(4).joinToString(" ")
        } else {
            card.maskedDisplayNumber
        }
        val expiryLine = if (includeExpiry && card.expiryMonth.isNotBlank() && card.expiryYear.isNotBlank()) {
            "\nValid Thru: ${card.formattedExpiry}"
        } else ""
        val cvvLine = if (mode == BankCardShareMode.FULL_TEXT && includeCvv && card.cvv.isNotBlank()) {
            "\nCVV: ${card.cvv}"
        } else ""
        val dueLine = card.dueDayOfMonth?.let { "\nBilling Due Day: Day $it of month" } ?: ""

        val text = buildString {
            append("\uD83D\uDCB3 BANK CARD DETAILS\n")
            append("Bank: ${card.bankName} (${card.cardNickname})\n")
            append("Type: ${card.network.displayName} ${card.tier.displayName} • ${card.cardType.displayName}\n")
            append("Card Number: $displayPan\n")
            append("Cardholder: ${card.cardholderName.ifBlank { userName }}")
            append(expiryLine)
            append(cvvLine)
            append(dueLine)
            append("\n\nShared via GiftVault Pro by \"$userName\"")
        }

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "${card.bankName} ${card.cardNickname} Card Details")
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(
            Intent.createChooser(intent, "Share Bank Card").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    private fun shareBankCardImage(card: BankCard, unmaskPan: Boolean, includeExpiry: Boolean) {
        try {
            val width = 1080
            val height = 680
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            val colors = when (card.customFinish) {
                "OBSIDIAN" -> intArrayOf(0xFF020617.toInt(), 0xFF1E293B.toInt(), 0xFF0F172A.toInt())
                "SAPPHIRE" -> intArrayOf(0xFF0C2461.toInt(), 0xFF1E3799.toInt(), 0xFF0F172A.toInt())
                "EMERALD" -> intArrayOf(0xFF064E3B.toInt(), 0xFF047857.toInt(), 0xFF022C22.toInt())
                "AMETHYST" -> intArrayOf(0xFF3B0764.toInt(), 0xFF581C87.toInt(), 0xFF1E1B4B.toInt())
                "ROSE_GOLD" -> intArrayOf(0xFF4C1D24.toInt(), 0xFF702834.toInt(), 0xFF381218.toInt())
                else -> intArrayOf(0xFF0F172A.toInt(), 0xFF1E293B.toInt(), 0xFF312E81.toInt())
            }
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), colors, null, Shader.TileMode.CLAMP)
            }
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 44f, 44f, bgPaint)

            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4f
                color = 0x55FFFFFF
            }
            canvas.drawRoundRect(2f, 2f, width - 2f, height - 2f, 44f, 44f, borderPaint)

            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            textPaint.textSize = 46f
            canvas.drawText(card.bankName.uppercase(), 64f, 108f, textPaint)

            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xB3FFFFFF.toInt()
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            subPaint.textSize = 26f
            val badge = "${card.network.displayName.uppercase()} • ${card.cardType.displayName.uppercase()}"
            canvas.drawText(badge, width - 64f - subPaint.measureText(badge), 100f, subPaint)

            // PAN
            textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textPaint.textSize = 52f
            val panText = if (unmaskPan) card.cardNumber.chunked(4).joinToString("  ") else "••••  ••••  ••••  ${card.lastFourDigits}"
            canvas.drawText(panText, 64f, 360f, textPaint)

            // Holder & Expiry
            subPaint.textSize = 22f
            canvas.drawText("CARDHOLDER", 64f, 520f, subPaint)
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textPaint.textSize = 36f
            canvas.drawText(card.cardholderName.ifBlank { "VALUED CARDHOLDER" }.uppercase(), 64f, 568f, textPaint)

            if (includeExpiry && card.expiryMonth.isNotBlank() && card.expiryYear.isNotBlank()) {
                val expLabel = "VALID THRU"
                canvas.drawText(expLabel, width - 64f - subPaint.measureText(expLabel), 520f, subPaint)
                val expVal = card.formattedExpiry
                canvas.drawText(expVal, width - 64f - textPaint.measureText(expVal), 568f, textPaint)
            }

            subPaint.textSize = 22f
            val footer = "Shared safely via GiftVault Pro"
            canvas.drawText(footer, (width - subPaint.measureText(footer)) / 2f, height - 34f, subPaint)

            val sharesDir = File(context.cacheDir, "shares").apply { if (!exists()) mkdirs() }
            val shareFile = File(sharesDir, "bankcard_${card.id}.png")
            FileOutputStream(shareFile).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
            bitmap.recycle()

            val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", shareFile)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(
                Intent.createChooser(shareIntent, "Share Bank Card Pass").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        } catch (_: Exception) {
            shareBankCard(card, BankCardShareMode.MASKED_TEXT, includeExpiry = includeExpiry)
        }
    }
}
