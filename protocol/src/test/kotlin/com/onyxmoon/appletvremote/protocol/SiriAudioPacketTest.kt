package com.onyxmoon.appletvremote.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SiriAudioPacketTest {
    @Test
    fun packsConcatenatedOpusFramesWithExactOffsetAndSizeTable() {
        val f1 = byteArrayOf(0x48, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07)
        val f2 = byteArrayOf(0x48, 0x10, 0x20, 0x30)
        val f3 = byteArrayOf(0x48, 0x7F, 0x7E, 0x7D, 0x7C, 0x7B)

        val content = SiriAudioPacket.buildContent(listOf(f1, f2, f3), rmsLevel = 0.42f)
        val packed = OpackCodec.pack(mapOf("_i" to "_siA", "_t" to 1L, "_c" to content))

        @Suppress("UNCHECKED_CAST")
        val decoded = OpackCodec.unpack(packed).first as Map<Any, Any?>
        assertEquals("_siA", decoded["_i"])
        assertEquals(1L, decoded["_t"])

        @Suppress("UNCHECKED_CAST")
        val c = decoded["_c"] as Map<Any, Any?>
        assertArrayEquals(f1 + f2 + f3, c[3L] as ByteArray)
        assertEquals(0.42, c[4L] as Double, 0.001)

        @Suppress("UNCHECKED_CAST")
        val frames = c[5L] as List<Map<Any, Any?>>
        assertEquals(3, frames.size)
        assertEquals(8L, frames[0][1L])
        assertEquals(0L, frames[0][2L])
        assertEquals(4L, frames[1][1L])
        assertEquals(8L, frames[1][2L])
        assertEquals(6L, frames[2][1L])
        assertEquals(12L, frames[2][2L])
    }

    @Test
    fun computesNormalizedRmsAudioLevelFromPcm16() {
        val silence = ShortArray(320) { 0 }
        assertEquals(0.0f, SiriAudioPacket.computeRmsLevel(silence), 0.0001f)

        val loud = ShortArray(320) { Short.MAX_VALUE }
        val loudRms = SiriAudioPacket.computeRmsLevel(loud)
        assertTrue("Expected loud RMS near 1.0, got $loudRms", loudRms > 0.99f && loudRms <= 1.0f)
    }
}
