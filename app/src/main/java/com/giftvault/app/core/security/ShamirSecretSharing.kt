package com.giftvault.app.core.security

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Pure GF(256) Shamir's Secret Sharing ("3-of-5 Paper Shards") Engine.
 * Supports:
 * 1) Master Key Sharding (splits 32-byte AES Master Key into 5 shards, any 3 reconstruct).
 * 2) Direct Embedded Mode (when encrypted wallet bytes fit under ~950 bytes, bundles payload right in shards).
 */
object ShamirSecretSharing {

    private const val PREFIX = "GVSS1"
    const val DEFAULT_THRESHOLD = 3
    const val DEFAULT_TOTAL_SHARDS = 5

    // GF(256) tables using AES primitive polynomial x^8 + x^4 + x^3 + x + 1 (0x11B)
    private val EXP = IntArray(512)
    private val LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            EXP[i] = x
            LOG[x] = i
            x = x shl 1
            if ((x and 0x100) != 0) {
                x = x xor 0x11B
            }
        }
        for (i in 255 until 512) {
            EXP[i] = EXP[i - 255]
        }
    }

    data class SecretShard(
        val index: Int, // 1..n (never 0)
        val threshold: Int,
        val totalShards: Int,
        val digestHex: String,
        val shareBytes: ByteArray,
        val embeddedPayload: ByteArray? = null
    ) {
        fun toQrString(): String {
            val b64Share = Base64.getUrlEncoder().withoutPadding().encodeToString(shareBytes)
            val b64Embed = embeddedPayload?.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) } ?: ""
            return "$PREFIX:$index:$threshold:$totalShards:$digestHex:$b64Share:$b64Embed"
        }
    }

    fun generateMasterKey32(): ByteArray = ByteArray(32).apply {
        SecureRandom().nextBytes(this)
    }

    fun splitSecret(
        secret: ByteArray,
        threshold: Int = DEFAULT_THRESHOLD,
        totalShards: Int = DEFAULT_TOTAL_SHARDS,
        embeddedPayload: ByteArray? = null
    ): List<SecretShard> {
        require(threshold in 2..totalShards) { "Threshold must be between 2 and totalShards" }
        require(totalShards in threshold..255) { "Total shards cannot exceed 255" }

        val rng = SecureRandom()
        val digest = sha256ShortHex(secret)
        val shares = Array(totalShards) { ByteArray(secret.size) }

        val coeffs = ByteArray(threshold)
        for (byteIdx in secret.indices) {
            coeffs[0] = secret[byteIdx]
            for (c in 1 until threshold) {
                coeffs[c] = rng.nextInt(256).toByte()
            }
            for (shardIdx in 0 until totalShards) {
                val x = shardIdx + 1 // Evaluation point x in 1..n
                shares[shardIdx][byteIdx] = evalPoly(coeffs, x).toByte()
            }
        }

        return (0 until totalShards).map { i ->
            SecretShard(
                index = i + 1,
                threshold = threshold,
                totalShards = totalShards,
                digestHex = digest,
                shareBytes = shares[i],
                embeddedPayload = embeddedPayload
            )
        }
    }

    fun parseShardQr(qrText: String): SecretShard? {
        if (!qrText.startsWith("$PREFIX:")) return null
        val parts = qrText.split(":")
        if (parts.size < 6) return null
        val index = parts[1].toIntOrNull() ?: return null
        val threshold = parts[2].toIntOrNull() ?: return null
        val total = parts[3].toIntOrNull() ?: return null
        val digest = parts[4]
        val shareBytes = try {
            Base64.getUrlDecoder().decode(parts[5])
        } catch (_: Exception) {
            return null
        }
        val embedded = if (parts.size >= 7 && parts[6].isNotBlank()) {
            try {
                Base64.getUrlDecoder().decode(parts[6])
            } catch (_: Exception) {
                null
            }
        } else null

        if (index !in 1..total || shareBytes.isEmpty()) return null
        return SecretShard(index, threshold, total, digest, shareBytes, embedded)
    }

    fun reconstructSecret(shards: List<SecretShard>): ByteArray {
        val unique = shards.distinctBy { it.index }
        require(unique.isNotEmpty()) { "No shards provided" }
        val threshold = unique.first().threshold
        val digest = unique.first().digestHex
        val secretLen = unique.first().shareBytes.size

        require(unique.size >= threshold) { "Need at least $threshold distinct shards (have ${unique.size})" }
        require(unique.all { it.digestHex == digest && it.shareBytes.size == secretLen && it.threshold == threshold }) {
            "Shards belong to different backup sets"
        }

        val subset = unique.take(threshold)
        val xs = subset.map { it.index }.toIntArray()
        val result = ByteArray(secretLen)

        for (byteIdx in 0 until secretLen) {
            var acc = 0
            for (i in subset.indices) {
                val xi = xs[i]
                val yi = subset[i].shareBytes[byteIdx].toInt() and 0xFF
                var basis = 1
                for (j in subset.indices) {
                    if (i != j) {
                        val xj = xs[j]
                        // Lagrange basis at x=0: mul (0 - xj) / (xi - xj) = xj / (xi xor xj) in GF(256)
                        val num = xj
                        val den = xi xor xj
                        basis = gfMul(basis, gfDiv(num, den))
                    }
                }
                acc = acc xor gfMul(yi, basis)
            }
            result[byteIdx] = acc.toByte()
        }

        require(sha256ShortHex(result) == digest) {
            "Reconstructed secret checksum mismatch — corrupted shard detected"
        }
        return result
    }

    /**
     * Generates a clean, high-contrast printable PNG sheet displaying all 5 Paper Shards with QR codes.
     */
    fun renderPrintableShardSheet(shards: List<SecretShard>, walletLabel: String = "GiftVault Pro"): Bitmap {
        val width = 1654
        val height = 2339 // A4-proportioned ~200 DPI
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 52f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 28f
        }
        val boxBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#4F46E5")
            textSize = 32f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        canvas.drawText("$walletLabel — 3-of-5 Recovery Shards", 80f, 110f, titlePaint)
        canvas.drawText("Store these 5 QR shards separately. Any 3 shards reconstruct your wallet offline.", 80f, 160f, subPaint)
        canvas.drawText("Set Digest: ${shards.firstOrNull()?.digestHex ?: ""}  •  Threshold: ${shards.firstOrNull()?.threshold ?: 3} of ${shards.size}", 80f, 204f, subPaint)

        val qrSize = 420
        val cols = 2
        val cardW = 700f
        val cardH = 610f
        val startX = 95f
        val startY = 260f
        val gapX = 64f
        val gapY = 48f

        shards.forEachIndexed { idx, shard ->
            val col = idx % cols
            val row = idx / cols
            val left = startX + col * (cardW + gapX)
            val top = startY + row * (cardH + gapY)

            canvas.drawRoundRect(left, top, left + cardW, top + cardH, 28f, 28f, boxBorderPaint)
            canvas.drawText("SHARD ${shard.index} OF ${shard.totalShards}", left + 36f, top + 60f, labelPaint)
            canvas.drawText("Set: ${shard.digestHex}", left + 36f, top + 100f, subPaint)

            val qrBmp = renderQrBitmap(shard.toQrString(), qrSize)
            canvas.drawBitmap(qrBmp, left + (cardW - qrSize) / 2f, top + 125f, null)
            qrBmp.recycle()

            canvas.drawText("Cut & keep in separate safe location", left + 36f, top + cardH - 28f, subPaint)
        }

        return bitmap
    }

    fun renderQrBitmap(content: String, sizePx: Int = 512): Bitmap {
        val hints = mapOf(
            EncodeHintType.MARGIN to 1
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            for (x in 0 until sizePx) {
                pixels[y * sizePx + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        }
    }

    private fun evalPoly(coeffs: ByteArray, x: Int): Int {
        var result = 0
        for (i in coeffs.size - 1 downTo 0) {
            result = gfMul(result, x) xor (coeffs[i].toInt() and 0xFF)
        }
        return result
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return EXP[(LOG[a] + LOG[b]) % 255]
    }

    private fun gfDiv(a: Int, b: Int): Int {
        require(b != 0) { "Division by zero in GF(256)" }
        if (a == 0) return 0
        return EXP[(LOG[a] - LOG[b] + 255) % 255]
    }

    private fun sha256ShortHex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }
}
