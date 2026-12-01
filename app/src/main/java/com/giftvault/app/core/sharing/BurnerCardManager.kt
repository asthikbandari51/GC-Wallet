package com.giftvault.app.core.sharing

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.giftvault.app.domain.model.GiftCard
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class BurnerCardPayload(
    val id: String,
    val merchant: String,
    val cardNumber: String,
    val pin: String? = null,
    val balance: Double,
    val currency: String,
    val createdAt: Long,
    val expiresAt: Long,
    val sharedBy: String
)

/**
 * Generates offline, time-bombed (15-minute / 1-view) "Burner" share cards in two modes:
 * 1) Encrypted GVBURN1 QR/text token for GiftVault-to-GiftVault ephemeral viewing.
 * 2) Self-contained single-file offline HTML pass with localStorage + timer burn lock for any browser.
 */
object BurnerCardManager {

    private const val PREFIX = "GVBURN1"
    const val BURNER_TTL_MS = 15 * 60 * 1000L // 15 minutes
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun createBurnerPayload(card: GiftCard, sharedBy: String, ttlMinutes: Int = 15): BurnerCardPayload {
        val now = System.currentTimeMillis()
        return BurnerCardPayload(
            id = UUID.randomUUID().toString().take(12),
            merchant = card.merchantName,
            cardNumber = card.cardNumber,
            pin = card.pin,
            balance = card.balance,
            currency = card.currency,
            createdAt = now,
            expiresAt = now + (ttlMinutes * 60_000L),
            sharedBy = sharedBy
        )
    }

    /**
     * Encrypts [payload] into a self-contained authenticated GVBURN1 QR/token string.
     */
    fun encodeBurnerToken(payload: BurnerCardPayload): String {
        val plainBytes = json.encodeToString(payload).toByteArray(StandardCharsets.UTF_8)
        val key = ByteArray(16).apply { SecureRandom().nextBytes(this) }
        val iv = ByteArray(12).apply { SecureRandom().nextBytes(this) }

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val ciphertext = cipher.doFinal(plainBytes)

        val keyB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(key)
        val ivB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(iv)
        val ctB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(ciphertext)
        return "$PREFIX:$keyB64:$ivB64:$ctB64"
    }

    fun decodeBurnerToken(token: String): BurnerCardPayload? {
        if (!token.trim().startsWith("$PREFIX:")) return null
        return try {
            val parts = token.trim().split(":")
            if (parts.size != 4) return null
            val key = Base64.getUrlDecoder().decode(parts[1])
            val iv = Base64.getUrlDecoder().decode(parts[2])
            val ciphertext = Base64.getUrlDecoder().decode(parts[3])

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            val plainBytes = cipher.doFinal(ciphertext)
            json.decodeFromString<BurnerCardPayload>(String(plainBytes, StandardCharsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Generates and shares a standalone 100% offline self-expiring HTML voucher pass.
     */
    fun shareBurnerHtmlPass(context: Context, payload: BurnerCardPayload) {
        val safeMerchant = payload.merchant.replace("<", "&lt;").replace(">", "&gt;")
        val safeCode = payload.cardNumber.replace("<", "&lt;").replace(">", "&gt;")
        val safePin = (payload.pin ?: "N/A").replace("<", "&lt;").replace(">", "&gt;")
        val safeSharer = payload.sharedBy.replace("<", "&lt;").replace(">", "&gt;")

        val html = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1.0" />
              <title>$safeMerchant — Burner Gift Pass</title>
              <style>
                * { box-sizing: border-box; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; }
                body { margin: 0; min-height: 100vh; display: flex; align-items: center; justify-content: center; background: linear-gradient(145deg, #090d1f, #171c40); color: #f8fafc; padding: 20px; }
                .glass { width: 100%; max-width: 420px; background: rgba(255,255,255,0.08); backdrop-filter: blur(22px); border: 1px solid rgba(255,255,255,0.22); border-radius: 28px; padding: 26px; box-shadow: 0 24px 48px rgba(0,0,0,0.45); text-align: center; }
                .badge { display: inline-block; background: rgba(239,68,68,0.22); border: 1px solid rgba(239,68,68,0.5); color: #fca5a5; padding: 4px 12px; border-radius: 999px; font-size: 11px; font-weight: 800; letter-spacing: 1px; }
                h1 { margin: 14px 0 4px; font-size: 24px; font-weight: 900; }
                .amt { font-size: 30px; font-weight: 900; color: #34d399; margin: 10px 0 18px; }
                .code-box { background: rgba(15,23,42,0.75); border: 1px solid rgba(165,180,252,0.35); border-radius: 16px; padding: 16px; margin-bottom: 14px; font-family: monospace; font-size: 20px; letter-spacing: 2px; font-weight: 800; word-break: break-all; }
                .pin { font-size: 15px; color: #cbd5e1; margin-bottom: 18px; font-family: monospace; }
                .timer { font-size: 16px; font-weight: 800; color: #fbbf24; margin-bottom: 16px; }
                button { width: 100%; padding: 14px; border: none; border-radius: 14px; font-weight: 800; font-size: 15px; cursor: pointer; margin-top: 8px; }
                .btn-copy { background: linear-gradient(135deg, #6366f1, #4f46e5); color: #fff; }
                .btn-burn { background: rgba(239,68,68,0.2); color: #fca5a5; border: 1px solid rgba(239,68,68,0.4); }
                .burned { filter: blur(18px); pointer-events: none; user-select: none; opacity: 0.25; }
              </style>
            </head>
            <body>
              <div class="glass">
                <div class="badge">SELF-DESTRUCTING BURNER PASS</div>
                <h1>$safeMerchant</h1>
                <div style="font-size:12px;color:#94a3b8;">Shared offline by $safeSharer</div>
                <div class="amt">${payload.currency} ${String.format("%.2f", payload.balance)}</div>
                <div id="secretArea">
                  <div class="code-box" id="cardCode">$safeCode</div>
                  <div class="pin">PIN: <strong id="cardPin">$safePin</strong></div>
                  <div class="timer" id="countdown">Expires in 15:00</div>
                  <button class="btn-copy" onclick="copyCode()">Copy Voucher Code</button>
                  <button class="btn-burn" onclick="burnNow()">Burn & Destroy Immediately</button>
                </div>
                <div id="burnedNotice" style="display:none;margin-top:16px;color:#f87171;font-weight:800;">
                  This Burner Pass has expired or already been viewed once and is permanently shredded.
                </div>
              </div>
              <script>
                const KEY = "gv_burn_${payload.id}";
                const EXPIRES_AT = ${payload.expiresAt};
                function burnNow() {
                  try { localStorage.setItem(KEY, "BURNED"); } catch(e) {}
                  document.getElementById("secretArea").classList.add("burned");
                  document.getElementById("cardCode").textContent = "XXXX XXXX XXXX";
                  document.getElementById("cardPin").textContent = "XXXX";
                  document.getElementById("burnedNotice").style.display = "block";
                }
                function copyCode() {
                  navigator.clipboard?.writeText("$safeCode");
                  alert("Copied! Shredding after checkout is recommended.");
                }
                if ((function(){ try { return localStorage.getItem(KEY) === "BURNED"; } catch(e) { return false; } })() || Date.now() > EXPIRES_AT) {
                  burnNow();
                } else {
                  setInterval(() => {
                    const rem = EXPIRES_AT - Date.now();
                    if (rem <= 0) { burnNow(); return; }
                    const m = Math.floor(rem / 60000);
                    const s = Math.floor((rem % 60000) / 1000);
                    document.getElementById("countdown").textContent = "Self-destructs in " + String(m).padStart(2,'0') + ":" + String(s).padStart(2,'0');
                  }, 1000);
                  window.addEventListener("pagehide", () => { try { localStorage.setItem(KEY, "BURNED"); } catch(e) {} });
                }
              </script>
            </body>
            </html>
        """.trimIndent()

        val sharesDir = File(context.cacheDir, "shares").apply { if (!exists()) mkdirs() }
        val fileName = "${payload.merchant.replace(Regex("[^A-Za-z0-9]"), "_")}_BurnerPass.html"
        val outFile = File(sharesDir, fileName)
        outFile.writeText(html, StandardCharsets.UTF_8)

        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/html"
            putExtra(Intent.EXTRA_SUBJECT, "Burner Gift Pass for ${payload.merchant} (15-min self-destruct)")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Share Offline Burner Pass").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }
}
