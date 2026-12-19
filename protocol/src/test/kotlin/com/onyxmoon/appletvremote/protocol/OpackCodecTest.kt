package com.onyxmoon.appletvremote.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class OpackCodecTest {
    @Test
    fun packsAndUnpacksPrimitivesAndSizedIntegers() {
        assertArrayEquals(byteArrayOf(0x04), OpackCodec.pack(null))
        assertNull(OpackCodec.unpack(byteArrayOf(0x04)).first)

        assertArrayEquals(byteArrayOf(0x01), OpackCodec.pack(true))
        assertArrayEquals(byteArrayOf(0x02), OpackCodec.pack(false))
        assertEquals(true, OpackCodec.unpack(byteArrayOf(0x01)).first)
        assertEquals(false, OpackCodec.unpack(byteArrayOf(0x02)).first)

        // Inline ints 0..39 encode as 0x08..0x2F
        assertArrayEquals(byteArrayOf(0x08), OpackCodec.pack(0))
        assertArrayEquals(byteArrayOf(0x2F), OpackCodec.pack(39))
        assertEquals(0L, OpackCodec.unpack(byteArrayOf(0x08)).first)
        assertEquals(39L, OpackCodec.unpack(byteArrayOf(0x2F)).first)

        // 1-byte, 2-byte, 4-byte, 8-byte little-endian ints
        assertArrayEquals(byteArrayOf(0x30, 0x28), OpackCodec.pack(40))
        assertArrayEquals(byteArrayOf(0x31, 0x00, 0x01), OpackCodec.pack(256))
        assertArrayEquals(byteArrayOf(0x32, 0x00, 0x00, 0x01, 0x00), OpackCodec.pack(65536))
        val big64 = 0x1122334455667788L
        assertEquals(big64, OpackCodec.unpack(OpackCodec.pack(big64)).first)

        // Float64
        val dbl = OpackCodec.pack(1000.0)
        assertEquals(0x36.toByte(), dbl[0])
        assertEquals(1000.0, OpackCodec.unpack(dbl).first as Double, 0.0001)

        // UUID
        val uuid = UUID.fromString("11223344-5566-7788-99aa-bbccddeeff00")
        assertEquals(uuid, OpackCodec.unpack(OpackCodec.pack(uuid)).first)
    }

    @Test
    fun packsAndUnpacksStringsBytesCollectionsAndEndlessContainers() {
        val longStr = "a".repeat(300)
        assertEquals(longStr, OpackCodec.unpack(OpackCodec.pack(longStr)).first)

        val longBytes = ByteArray(400) { (it % 251).toByte() }
        assertArrayEquals(longBytes, OpackCodec.unpack(OpackCodec.pack(longBytes)).first as ByteArray)

        // Endless list (>= 15 items ends with 0x03)
        val bigList = (0 until 18).map { it.toLong() }
        val packedList = OpackCodec.pack(bigList)
        assertEquals(0xDF.toByte(), packedList[0])
        assertEquals(0x03.toByte(), packedList.last())
        assertEquals(bigList, OpackCodec.unpack(packedList).first)

        // Endless dict (>= 15 entries ends with 0x03)
        val bigMap = linkedMapOf<Any, Any?>()
        for (i in 0 until 16) bigMap["k$i"] = i.toLong()
        val packedMap = OpackCodec.pack(bigMap)
        assertEquals(0xEF.toByte(), packedMap[0])
        assertEquals(0x03.toByte(), packedMap.last())
        assertEquals(bigMap, OpackCodec.unpack(packedMap).first)
    }

    @Test
    fun deduplicatesRepeatedValuesUsingObjectTableUidReferences() {
        val msg = linkedMapOf<Any, Any?>(
            "_i" to "_hidC",
            "_t" to 2L,
            "_c" to linkedMapOf<Any, Any?>("_hidC" to 14L, "_hBtS" to 1L),
            "_x" to 1024L,
        )
        val packed = OpackCodec.pack(msg)
        // Second "_hidC" must be back-referenced rather than serialized raw twice
        val rawStr = "_hidC".encodeToByteArray()
        var occurrences = 0
        for (i in 0..packed.size - rawStr.size) {
            if (packed.sliceArray(i until i + rawStr.size).contentEquals(rawStr)) occurrences++
        }
        assertEquals(1, occurrences)

        @Suppress("UNCHECKED_CAST")
        val decoded = OpackCodec.unpack(packed).first as Map<Any, Any?>
        assertEquals("_hidC", decoded["_i"])
        assertEquals(2L, decoded["_t"])
        assertEquals(1024L, decoded["_x"])
        @Suppress("UNCHECKED_CAST")
        val inner = decoded["_c"] as Map<Any, Any?>
        assertEquals(14L, inner["_hidC"])
        assertEquals(1L, inner["_hBtS"])
        assertTrue(packed.size < 45)
    }
}
