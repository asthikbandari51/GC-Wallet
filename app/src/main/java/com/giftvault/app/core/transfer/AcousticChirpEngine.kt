package com.giftvault.app.core.transfer

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Serializable
data class ChirpVoucherPayload(
    val m: String, // Merchant
    val c: String, // Card Number / Code
    val p: String? = null, // PIN
    val b: Double = 0.0, // Balance
    val e: String? = null // Expiry ISO yyyy-MM-dd
)

/**
 * Offline Acoustic / Near-Ultrasonic FSK Voucher Beaming Engine.
 * Encodes a single gift card into a 2–3 second Frequency-Shift Keying (FSK) audio chirp
 * with Goertzel receiver demodulation and CRC-16 integrity verification.
 */
object AcousticChirpEngine {

    const val SAMPLE_RATE = 44100
    const val BIT_DURATION_SAMPLES = 960 // ~21.7 ms per bit (~46 bps -> ~2-3s for a typical voucher)
    private val MAGIC = byteArrayOf(0x47, 0x56) // "GV"

    // Frequency plans (Hz)
    private const val ULTRA_SYNC_FREQ = 16500.0
    private const val ULTRA_F0 = 17400.0
    private const val ULTRA_F1 = 18300.0

    private const val AUDIBLE_SYNC_FREQ = 2100.0
    private const val AUDIBLE_F0 = 2800.0
    private const val AUDIBLE_F1 = 3500.0

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun encodeVoucherToPacket(payload: ChirpVoucherPayload): ByteArray {
        val jsonBytes = json.encodeToString(payload).toByteArray(StandardCharsets.UTF_8)
        require(jsonBytes.size <= 240) { "Voucher payload too large for acoustic chirp (${jsonBytes.size} bytes)" }

        val packetBody = ByteArray(4 + jsonBytes.size)
        packetBody[0] = MAGIC[0]
        packetBody[1] = MAGIC[1]
        packetBody[2] = 0x01 // Version
        packetBody[3] = jsonBytes.size.toByte()
        System.arraycopy(jsonBytes, 0, packetBody, 4, jsonBytes.size)

        val crc = crc16Ccitt(packetBody)
        return ByteBuffer.allocate(packetBody.size + 2)
            .put(packetBody)
            .putShort(crc.toShort())
            .array()
    }

    fun decodePacketToVoucher(packet: ByteArray): ChirpVoucherPayload? {
        if (packet.size < 6) return null
        if (packet[0] != MAGIC[0] || packet[1] != MAGIC[1] || packet[2] != 0x01.toByte()) return null
        val len = packet[3].toInt() and 0xFF
        if (packet.size != 4 + len + 2) return null

        val body = packet.copyOfRange(0, 4 + len)
        val expectedCrc = ((packet[4 + len].toInt() and 0xFF) shl 8) or (packet[5 + len].toInt() and 0xFF)
        if (crc16Ccitt(body) != expectedCrc) return null

        return try {
            val str = String(packet, 4, len, StandardCharsets.UTF_8)
            json.decodeFromString<ChirpVoucherPayload>(str)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Synthesizes FSK PCM samples for a [packet] (pure JVM/Android DSP).
     * Framing: [4 preamble sync symbols] + [0xAA sync byte] + [packet bytes MSB-first] + [2 trailing guard bits]
     */
    fun synthesizePcmSamples(packet: ByteArray, ultrasonic: Boolean = true): ShortArray {
        val syncFreq = if (ultrasonic) ULTRA_SYNC_FREQ else AUDIBLE_SYNC_FREQ
        val f0 = if (ultrasonic) ULTRA_F0 else AUDIBLE_F0
        val f1 = if (ultrasonic) ULTRA_F1 else AUDIBLE_F1

        val framedBytes = byteArrayOf(0xAA.toByte(), 0x55.toByte()) + packet
        val totalDataBits = framedBytes.size * 8
        val preambleSymbols = 4
        val totalSamples = (preambleSymbols + totalDataBits + 1) * BIT_DURATION_SAMPLES
        val output = ShortArray(totalSamples)

        var cursor = 0

        // 1. Preamble sync tones so receiver locks symbol boundary cleanly
        for (p in 0 until preambleSymbols) {
            val freq = if (p % 2 == 0) syncFreq else f1
            writeToneSymbol(output, cursor, BIT_DURATION_SAMPLES, freq)
            cursor += BIT_DURATION_SAMPLES
        }

        // 2. Framed FSK bits
        for (byte in framedBytes) {
            for (bitIdx in 7 downTo 0) {
                val bit = (byte.toInt() ushr bitIdx) and 1
                writeToneSymbol(output, cursor, BIT_DURATION_SAMPLES, if (bit == 1) f1 else f0)
                cursor += BIT_DURATION_SAMPLES
            }
        }

        // Trailing silence guard
        return output
    }

    /**
     * Demodulates FSK PCM audio samples back into a verified [ChirpVoucherPayload].
     * Performs symbol-phase alignment search + Goertzel dual-frequency detection.
     */
    fun demodulatePcmSamples(samples: ShortArray, ultrasonic: Boolean = true): ChirpVoucherPayload? {
        val f0 = if (ultrasonic) ULTRA_F0 else AUDIBLE_F0
        val f1 = if (ultrasonic) ULTRA_F1 else AUDIBLE_F1
        val step = BIT_DURATION_SAMPLES

        if (samples.size < step * 24) return null

        // Coarse search across 4 phase offsets inside a symbol period for resilience to arbitrary start time
        for (phaseShift in 0 until step step (step / 4)) {
            val bits = ArrayList<Int>()
            var pos = phaseShift
            while (pos + step <= samples.size) {
                val e0 = goertzelMagnitude(samples, pos, step, f0)
                val e1 = goertzelMagnitude(samples, pos, step, f1)
                bits.add(if (e1 > e0) 1 else 0)
                pos += step
            }

            // Slide bit-by-bit looking for sync pattern 0xAA 0x55 (10101010 01010101) followed by "GV" (0x47, 0x56)
            for (startBit in 0 until (bits.size - 48)) {
                val b0 = readByte(bits, startBit)
                val b1 = readByte(bits, startBit + 8)
                if (b0 == 0xAA && b1 == 0x55) {
                    val m0 = readByte(bits, startBit + 16)
                    val m1 = readByte(bits, startBit + 24)
                    if (m0 == 0x47 && m1 == 0x56) {
                        val len = readByte(bits, startBit + 40)
                        val totalBytes = 4 + len + 2
                        if (len in 1..240 && startBit + 16 + totalBytes * 8 <= bits.size) {
                            val packet = ByteArray(totalBytes)
                            for (i in 0 until totalBytes) {
                                packet[i] = readByte(bits, startBit + 16 + i * 8).toByte()
                            }
                            decodePacketToVoucher(packet)?.let { return it }
                        }
                    }
                }
            }
        }
        return null
    }

    suspend fun playChirp(payload: ChirpVoucherPayload, ultrasonic: Boolean = true) = withContext(Dispatchers.IO) {
        val packet = encodeVoucherToPacket(payload)
        val pcm = synthesizePcmSamples(packet, ultrasonic)

        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(pcm.size * 2)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            val durationMs = (pcm.size.toLong() * 1000L / SAMPLE_RATE) + 250L
            kotlinx.coroutines.delay(durationMs)
        } finally {
            try {
                track.stop()
                track.release()
            } catch (_: Exception) {}
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun listenForChirp(
        ultrasonic: Boolean = true,
        timeoutMs: Long = 12000L
    ): ChirpVoucherPayload? = withContext(Dispatchers.Default) {
        val bufferSize = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(SAMPLE_RATE / 2)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.UNPROCESSED.takeIf { android.os.Build.VERSION.SDK_INT >= 24 }
                ?: MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return@withContext null
        }

        val maxSamples = SAMPLE_RATE * 6 // Rolling 6-second ring buffer
        val ringBuffer = ShortArray(maxSamples)
        var totalCaptured = 0
        val chunk = ShortArray(2048)
        val startTime = System.currentTimeMillis()

        try {
            recorder.startRecording()
            while (currentCoroutineContext().isActive && (System.currentTimeMillis() - startTime) < timeoutMs) {
                val read = recorder.read(chunk, 0, chunk.size)
                if (read > 0) {
                    if (totalCaptured + read <= maxSamples) {
                        System.arraycopy(chunk, 0, ringBuffer, totalCaptured, read)
                        totalCaptured += read
                    } else {
                        // Slide buffer left
                        val keep = maxSamples - read
                        System.arraycopy(ringBuffer, read, ringBuffer, 0, keep)
                        System.arraycopy(chunk, 0, ringBuffer, keep, read)
                        totalCaptured = maxSamples
                    }

                    // Attempt decode every ~16k samples (~0.35s) once we have >= 1.5s
                    if (totalCaptured >= SAMPLE_RATE && (totalCaptured % 16384) < read) {
                        val slice = ringBuffer.copyOfRange(0, totalCaptured)
                        demodulatePcmSamples(slice, ultrasonic)?.let { return@withContext it }
                        // Also automatically probe opposite band in case sender used audible/ultrasonic toggle
                        demodulatePcmSamples(slice, !ultrasonic)?.let { return@withContext it }
                    }
                }
            }
            null
        } finally {
            try {
                recorder.stop()
                recorder.release()
            } catch (_: Exception) {}
        }
    }

    private fun writeToneSymbol(buffer: ShortArray, offset: Int, count: Int, freq: Double) {
        val omega = 2.0 * PI * freq / SAMPLE_RATE
        for (i in 0 until count) {
            // Raised-cosine fade on first/last 12% of symbol to eliminate spectral clicks
            val edge = count * 0.12
            val env = when {
                i < edge -> 0.5 * (1.0 - cos(PI * i / edge))
                i > count - edge -> 0.5 * (1.0 - cos(PI * (count - i) / edge))
                else -> 1.0
            }
            val sample = (sin(omega * i) * env * 28000.0).toInt().coerceIn(-32767, 32767)
            buffer[offset + i] = sample.toShort()
        }
    }

    private fun goertzelMagnitude(samples: ShortArray, offset: Int, count: Int, targetFreq: Double): Double {
        val k = (0.5 + count * targetFreq / SAMPLE_RATE).toInt()
        val omega = (2.0 * PI * k) / count
        val coeff = 2.0 * cos(omega)
        var q0: Double
        var q1 = 0.0
        var q2 = 0.0
        for (i in 0 until count) {
            q0 = coeff * q1 - q2 + samples[offset + i].toDouble()
            q2 = q1
            q1 = q0
        }
        return q1 * q1 + q2 * q2 - q1 * q2 * coeff
    }

    private fun readByte(bits: List<Int>, start: Int): Int {
        var v = 0
        for (i in 0 until 8) {
            v = (v shl 1) or bits[start + i]
        }
        return v
    }

    private fun crc16Ccitt(data: ByteArray): Int {
        var crc = 0xFFFF
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            for (bit in 0 until 8) {
                crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x1021) else (crc shl 1)
                crc = crc and 0xFFFF
            }
        }
        return crc
    }
}
