package com.giftvault.app.core.transfer

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.min

/**
 * Pure offline Luby Transform (LT) Rateless Fountain Code Engine for air-gapped QR streaming.
 * Encodes arbitrarily sized encrypted wallet payloads into an infinite stream of self-describing
 * XOR droplets so a receiver camera can reconstruct 100% of data even with dropped/glared frames.
 */
object FountainCodeEngine {

    private const val PREFIX = "GVLT1"
    const val DEFAULT_BLOCK_SIZE = 160

    data class EncodedStreamHeader(
        val totalRawBytes: Int,
        val compressedBytes: ByteArray,
        val totalBlocks: Int,
        val blockSize: Int,
        val crc32: Long,
        val sourceBlocks: List<ByteArray>
    )

    data class FountainProgress(
        val recoveredBlocks: Int,
        val totalBlocks: Int,
        val pendingDroplets: Int,
        val isComplete: Boolean,
        val rawBytes: ByteArray? = null,
        val error: String? = null
    ) {
        val fraction: Float
            get() = if (totalBlocks > 0) (recoveredBlocks.toFloat() / totalBlocks.toFloat()).coerceIn(0f, 1f) else 0f
    }

    fun prepareStream(rawPayload: ByteArray, blockSize: Int = DEFAULT_BLOCK_SIZE): EncodedStreamHeader {
        val compressed = gzipCompress(rawPayload)
        val crc = crc32Of(compressed)
        val k = ceil(compressed.size.toDouble() / blockSize.toDouble()).toInt().coerceAtLeast(1)

        val blocks = ArrayList<ByteArray>(k)
        for (i in 0 until k) {
            val start = i * blockSize
            val end = min(start + blockSize, compressed.size)
            val block = ByteArray(blockSize)
            System.arraycopy(compressed, start, block, 0, end - start)
            blocks.add(block)
        }

        return EncodedStreamHeader(
            totalRawBytes = compressed.size,
            compressedBytes = compressed,
            totalBlocks = k,
            blockSize = blockSize,
            crc32 = crc,
            sourceBlocks = blocks
        )
    }

    /**
     * Produces droplet QR string for a given [seed].
     * First K seeds emit systematic degree-1 blocks in order for instant best-case capture;
     * subsequent seeds use deterministic Soliton-like degree sampling for erasure resilience.
     */
    fun generateDropletQr(header: EncodedStreamHeader, seed: Int): String {
        val indices = sampleIndices(header.totalBlocks, seed)
        val xored = ByteArray(header.blockSize)
        for (idx in indices) {
            val block = header.sourceBlocks[idx]
            for (b in 0 until header.blockSize) {
                xored[b] = (xored[b].toInt() xor block[b].toInt()).toByte()
            }
        }
        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(xored)
        return "$PREFIX:${header.totalRawBytes}:${header.totalBlocks}:${header.blockSize}:${header.crc32.toString(16)}:$seed:$b64"
    }

    /**
     * Stateful Belief Propagation (Peeling) Decoder.
     */
    class Decoder {
        private var expectedTotalBytes: Int = -1
        private var totalBlocks: Int = -1
        private var blockSize: Int = DEFAULT_BLOCK_SIZE
        private var expectedCrc: Long = -1L

        private var solvedBlocks: Array<ByteArray?> = emptyArray()
        private var solvedCount: Int = 0
        private val seenSeeds = HashSet<Int>()

        private class Equation(
            val neighbors: MutableSet<Int>,
            val data: ByteArray
        )

        private val pending = ArrayList<Equation>()
        private var completedPayload: ByteArray? = null

        fun reset() {
            expectedTotalBytes = -1
            totalBlocks = -1
            expectedCrc = -1L
            solvedBlocks = emptyArray()
            solvedCount = 0
            seenSeeds.clear()
            pending.clear()
            completedPayload = null
        }

        fun ingestQrFrame(frameText: String): FountainProgress? {
            if (!frameText.startsWith("$PREFIX:")) return null
            val parts = frameText.split(":")
            if (parts.size != 7) return null

            val totalBytes = parts[1].toIntOrNull() ?: return null
            val k = parts[2].toIntOrNull() ?: return null
            val bSize = parts[3].toIntOrNull() ?: return null
            val crc = parts[4].toLongOrNull(16) ?: return null
            val seed = parts[5].toIntOrNull() ?: return null
            val payloadBytes = try {
                Base64.getUrlDecoder().decode(parts[6])
            } catch (_: Exception) {
                return null
            }
            if (payloadBytes.size != bSize || k <= 0) return null

            if (totalBlocks != k || expectedCrc != crc || expectedTotalBytes != totalBytes) {
                reset()
                expectedTotalBytes = totalBytes
                totalBlocks = k
                blockSize = bSize
                expectedCrc = crc
                solvedBlocks = arrayOfNulls(k)
            }

            completedPayload?.let {
                return FountainProgress(k, k, 0, true, it)
            }

            if (!seenSeeds.add(seed)) {
                return FountainProgress(solvedCount, totalBlocks, pending.size, false)
            }

            val neighbors = sampleIndices(totalBlocks, seed).toMutableSet()
            val data = payloadBytes.copyOf()

            // Peel already known source blocks out of this droplet
            val iter = neighbors.iterator()
            while (iter.hasNext()) {
                val idx = iter.next()
                val known = solvedBlocks[idx]
                if (known != null) {
                    xorInPlace(data, known)
                    iter.remove()
                }
            }

            if (neighbors.size == 1) {
                solveBlockAndCascade(neighbors.first(), data)
            } else if (neighbors.size > 1) {
                pending.add(Equation(neighbors, data))
            }

            if (solvedCount == totalBlocks) {
                val compressed = ByteArray(expectedTotalBytes)
                var offset = 0
                for (i in 0 until totalBlocks) {
                    val blk = solvedBlocks[i] ?: break
                    val copyLen = min(blockSize, expectedTotalBytes - offset)
                    if (copyLen > 0) {
                        System.arraycopy(blk, 0, compressed, offset, copyLen)
                        offset += copyLen
                    }
                }
                val actualCrc = crc32Of(compressed)
                return if (actualCrc == expectedCrc) {
                    val decompressed = gzipDecompress(compressed)
                    completedPayload = decompressed
                    FountainProgress(totalBlocks, totalBlocks, 0, true, decompressed)
                } else {
                    FountainProgress(solvedCount, totalBlocks, pending.size, false, error = "CRC verification mismatch; keep scanning")
                }
            }

            return FountainProgress(solvedCount, totalBlocks, pending.size, false)
        }

        private fun solveBlockAndCascade(index: Int, data: ByteArray) {
            val queue = ArrayDeque<Pair<Int, ByteArray>>()
            queue.addLast(index to data)

            while (queue.isNotEmpty()) {
                val (idx, blk) = queue.removeFirst()
                if (solvedBlocks[idx] != null) continue
                solvedBlocks[idx] = blk
                solvedCount++

                val pIter = pending.iterator()
                while (pIter.hasNext()) {
                    val eq = pIter.next()
                    if (eq.neighbors.remove(idx)) {
                        xorInPlace(eq.data, blk)
                        if (eq.neighbors.isEmpty()) {
                            pIter.remove()
                        } else if (eq.neighbors.size == 1) {
                            val lastIdx = eq.neighbors.first()
                            pIter.remove()
                            if (solvedBlocks[lastIdx] == null) {
                                queue.addLast(lastIdx to eq.data)
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Deterministic degree & index sampler identical on sender and receiver.
     */
    internal fun sampleIndices(k: Int, seed: Int): IntArray {
        if (k == 1) return intArrayOf(0)
        // First pass systematic phase (seeds 0 until k) guarantees minimum overhead when no frames drop
        if (seed in 0 until k) {
            return intArrayOf(seed)
        }

        var state = (seed * 0x9E3779B9.toInt()) xor 0x6C62272E
        if (state == 0) state = 0x1234567

        fun nextInt(bound: Int): Int {
            state = state xor (state shl 13)
            state = state xor (state ushr 17)
            state = state xor (state shl 5)
            return ((state ushr 1) % bound).let { if (it < 0) it + bound else it }
        }

        fun nextUnitDouble(): Double {
            return nextInt(100000).toDouble() / 100000.0
        }

        // Compact Ideal/Robust Soliton hybrid degree selection
        val u = nextUnitDouble()
        val degree = when {
            u < 0.14 -> 1
            u < 0.62 -> 2
            u < 0.80 -> 3
            u < 0.90 -> min(k, 4 + nextInt(3))
            else -> min(k, (k / 2).coerceAtLeast(2))
        }.coerceIn(1, k)

        val chosen = LinkedHashSet<Int>(degree)
        while (chosen.size < degree) {
            chosen.add(nextInt(k))
        }
        return chosen.toIntArray()
    }

    private fun xorInPlace(target: ByteArray, other: ByteArray) {
        for (i in target.indices) {
            target[i] = (target[i].toInt() xor other[i].toInt()).toByte()
        }
    }

    private fun crc32Of(bytes: ByteArray): Long {
        val crc = CRC32()
        crc.update(bytes)
        return crc.value
    }

    private fun gzipCompress(data: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(data) }
        return baos.toByteArray()
    }

    private fun gzipDecompress(compressed: ByteArray): ByteArray {
        ByteArrayInputStream(compressed).use { bais ->
            GZIPInputStream(bais).use { gzis ->
                return gzis.readBytes()
            }
        }
    }
}
