package com.giftvault.app.core.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.security.SecureRandom

class ShamirSecretSharingTest {

    @Test
    fun `split 3-of-5 and reconstruct from every 3-shard combination`() {
        val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val shards = ShamirSecretSharing.splitSecret(secret, threshold = 3, totalShards = 5)
        assertEquals(5, shards.size)

        // Verify all C(5,3) = 10 distinct 3-shard combinations reconstruct the exact secret
        var combosTested = 0
        for (i in 0 until 5) {
            for (j in i + 1 until 5) {
                for (k in j + 1 until 5) {
                    val parsed = listOf(shards[i], shards[j], shards[k]).map {
                        val qr = it.toQrString()
                        val decoded = ShamirSecretSharing.parseShardQr(qr)
                        assertNotNull(decoded)
                        decoded!!
                    }
                    val recovered = ShamirSecretSharing.reconstructSecret(parsed)
                    assertArrayEquals("Failed on combination ($i,$j,$k)", secret, recovered)
                    combosTested++
                }
            }
        }
        assertEquals(10, combosTested)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects reconstruction with fewer than 3 shards`() {
        val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val shards = ShamirSecretSharing.splitSecret(secret, threshold = 3, totalShards = 5)
        ShamirSecretSharing.reconstructSecret(shards.take(2))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `detects tampered shard via digest verification`() {
        val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val shards = ShamirSecretSharing.splitSecret(secret, threshold = 3, totalShards = 5)
        val corruptedBytes = shards[0].shareBytes.copyOf().apply { this[0] = (this[0].toInt() xor 0xFF).toByte() }
        val corrupted = shards[0].copy(shareBytes = corruptedBytes)
        ShamirSecretSharing.reconstructSecret(listOf(corrupted, shards[1], shards[2]))
    }
}
