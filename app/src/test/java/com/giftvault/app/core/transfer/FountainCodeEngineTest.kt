package com.giftvault.app.core.transfer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FountainCodeEngineTest {

    @Test
    fun `fountain decoder reconstructs payload despite dropped and scrambled droplets`() {
        val payload = ByteArray(2400) { (it * 31 + 7).toByte() }
        val header = FountainCodeEngine.prepareStream(payload, blockSize = 128)
        assertTrue(header.totalBlocks > 4)

        val decoder = FountainCodeEngine.Decoder()
        val rng = Random(12345)
        var lastProgress: FountainCodeEngine.FountainProgress? = null

        // Skip first 40% of systematic phase & randomly drop ~35% of remaining frames
        for (seed in 0 until 250) {
            if (seed < header.totalBlocks / 2) continue // force non-systematic LT fountain recovery
            if (rng.nextDouble() < 0.35) continue // simulate glare/frame drop

            val qr = FountainCodeEngine.generateDropletQr(header, seed)
            val progress = decoder.ingestQrFrame(qr)
            assertNotNull(progress)
            lastProgress = progress
            if (progress!!.isComplete) break
        }

        assertNotNull(lastProgress)
        assertTrue("Decoder did not complete in 250 seeds", lastProgress!!.isComplete)
        assertArrayEquals(payload, lastProgress.rawBytes)
    }

    @Test
    fun `acoustic chirp PCM loopback decodes voucher packet cleanly on ultrasonic and audible plans`() {
        val voucher = ChirpVoucherPayload(
            m = "Myntra",
            c = "6001720099114422",
            p = "4821",
            b = 1500.0,
            e = "2027-06-30"
        )
        val packet = AcousticChirpEngine.encodeVoucherToPacket(voucher)

        for (ultrasonic in listOf(true, false)) {
            val samples = AcousticChirpEngine.synthesizePcmSamples(packet, ultrasonic = ultrasonic)
            // Prepend arbitrary dead air / offset to test receiver phase alignment
            val paddedSamples = ShortArray(AcousticChirpEngine.BIT_DURATION_SAMPLES / 2 + samples.size)
            System.arraycopy(samples, 0, paddedSamples, AcousticChirpEngine.BIT_DURATION_SAMPLES / 2, samples.size)

            val decoded = AcousticChirpEngine.demodulatePcmSamples(paddedSamples, ultrasonic = ultrasonic)
            assertNotNull("Failed loopback for ultrasonic=$ultrasonic", decoded)
            assertEqualsCompat(voucher, decoded!!)
        }
    }

    private fun assertEqualsCompat(expected: ChirpVoucherPayload, actual: ChirpVoucherPayload) {
        org.junit.Assert.assertEquals(expected.m, actual.m)
        org.junit.Assert.assertEquals(expected.c, actual.c)
        org.junit.Assert.assertEquals(expected.p, actual.p)
        org.junit.Assert.assertEquals(expected.b, actual.b, 0.001)
        org.junit.Assert.assertEquals(expected.e, actual.e)
    }
}
