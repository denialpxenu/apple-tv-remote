package com.onyxmoon.appletvremote.protocol

import java.io.ByteArrayOutputStream

enum class TlvTag(val code: Int) {
    Method(0x00),
    Identifier(0x01),
    Salt(0x02),
    PublicKey(0x03),
    Proof(0x04),
    EncryptedData(0x05),
    SeqNo(0x06),
    Error(0x07),
    BackOff(0x08),
    Certificate(0x09),
    Signature(0x0A),
    Permissions(0x0B),
    FragmentData(0x0C),
    FragmentLast(0x0D),
    Name(0x11),
    Flags(0x13);

    companion object {
        fun fromCode(code: Int): TlvTag? = entries.firstOrNull { it.code == code }
    }
}

enum class TlvErrorCode(val code: Int) {
    Unknown(0x01),
    Authentication(0x02),
    BackOff(0x03),
    MaxPeers(0x04),
    MaxTries(0x05),
    Unavailable(0x06),
    Busy(0x07);

    companion object {
        fun fromCode(code: Int): TlvErrorCode = entries.firstOrNull { it.code == code } ?: Unknown
    }
}

object Tlv8Codec {
    fun read(data: ByteArray): Map<TlvTag, ByteArray> {
        val result = linkedMapOf<TlvTag, ByteArrayOutputStream>()
        var pos = 0
        while (pos < data.size) {
            if (pos + 2 > data.size) throw IllegalArgumentException("Truncated TLV8 header at $pos")
            val tagCode = data[pos].toInt() and 0xFF
            val len = data[pos + 1].toInt() and 0xFF
            pos += 2
            if (pos + len > data.size) throw IllegalArgumentException("Truncated TLV8 value at $pos")
            val tag = TlvTag.fromCode(tagCode)
            if (tag != null) {
                val buf = result.getOrPut(tag) { ByteArrayOutputStream() }
                buf.write(data, pos, len)
            }
            pos += len
        }
        return result.mapValues { it.value.toByteArray() }
    }

    fun write(items: Map<TlvTag, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((tag, value) in items) {
            if (value.isEmpty()) {
                out.write(tag.code)
                out.write(0)
                continue
            }
            var offset = 0
            while (offset < value.size) {
                val chunk = minOf(255, value.size - offset)
                out.write(tag.code)
                out.write(chunk)
                out.write(value, offset, chunk)
                offset += chunk
            }
        }
        return out.toByteArray()
    }

    fun errorCode(tlv: Map<TlvTag, ByteArray>): TlvErrorCode? {
        val raw = tlv[TlvTag.Error] ?: return null
        if (raw.isEmpty()) return TlvErrorCode.Unknown
        return TlvErrorCode.fromCode(raw[0].toInt() and 0xFF)
    }
}
