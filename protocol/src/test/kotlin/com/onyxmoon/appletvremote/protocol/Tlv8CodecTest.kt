package com.onyxmoon.appletvremote.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class Tlv8CodecTest {
    @Test
    fun splitsAndReassemblesValuesLargerThan255Bytes() {
        val largePubKey = ByteArray(384) { (it * 7 % 256).toByte() }
        val encoded = Tlv8Codec.write(
            linkedMapOf(
                TlvTag.SeqNo to byteArrayOf(0x03),
                TlvTag.PublicKey to largePubKey,
                TlvTag.Proof to ByteArray(64) { 0x5A },
            )
        )
        // Must split 384 bytes into 255 + 129 TLV chunks under tag 0x03
        val decoded = Tlv8Codec.read(encoded)
        assertArrayEquals(byteArrayOf(0x03), decoded[TlvTag.SeqNo])
        assertArrayEquals(largePubKey, decoded[TlvTag.PublicKey])
        assertEquals(64, decoded[TlvTag.Proof]?.size)
    }

    @Test
    fun formatsErrorCodesCleanly() {
        val raw = Tlv8Codec.write(
            linkedMapOf(
                TlvTag.SeqNo to byteArrayOf(0x04),
                TlvTag.Error to byteArrayOf(TlvErrorCode.Authentication.code.toByte()),
            )
        )
        val decoded = Tlv8Codec.read(raw)
        assertEquals(TlvErrorCode.Authentication, Tlv8Codec.errorCode(decoded))
    }
}
