package com.onyxmoon.appletvremote.protocol

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * Apple OPACK binary serialization codec used by Companion Link (`_companion-link._tcp`).
 * Matches Apple CoreUtils / pyatv OPACK encoding, including object-table UID deduplication
 * and endless list/dict (`0xDF`/`0xEF` ... `0x03`) containers.
 */
object OpackCodec {
    private class ByteKey(val bytes: ByteArray) {
        override fun equals(other: Any?): Boolean = other is ByteKey && bytes.contentEquals(other.bytes)
        override fun hashCode(): Int = bytes.contentHashCode()
    }

    fun pack(data: Any?): ByteArray = packNode(data, mutableListOf())

    fun unpack(data: ByteArray): Pair<Any?, ByteArray> {
        val state = UnpackCursor(data, 0, mutableListOf())
        val value = unpackNode(state)
        val remaining = data.copyOfRange(state.pos, data.size)
        return value to remaining
    }

    private fun packNode(data: Any?, objectList: MutableList<ByteKey>): ByteArray {
        var packed: ByteArray = when (data) {
            null -> byteArrayOf(0x04)
            is Boolean -> byteArrayOf(if (data) 0x01 else 0x02)
            is UUID -> ByteArrayOutputStream(17).apply {
                write(0x05)
                val bb = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
                bb.putLong(data.mostSignificantBits)
                bb.putLong(data.leastSignificantBits)
                write(bb.array())
            }.toByteArray()
            is Byte -> packInt(data.toLong())
            is Short -> packInt(data.toLong())
            is Int -> packInt(data.toLong())
            is Long -> packInt(data)
            is Float -> ByteBuffer.allocate(9).order(ByteOrder.LITTLE_ENDIAN)
                .put(0x36.toByte()).putDouble(data.toDouble()).array()
            is Double -> ByteBuffer.allocate(9).order(ByteOrder.LITTLE_ENDIAN)
                .put(0x36.toByte()).putDouble(data).array()
            is String -> packString(data)
            is ByteArray -> packBytes(data)
            is List<*> -> {
                val out = ByteArrayOutputStream()
                out.write(0xD0 + minOf(data.size, 0x0F))
                for (item in data) out.write(packNode(item, objectList))
                if (data.size >= 0x0F) out.write(0x03)
                out.toByteArray()
            }
            is Map<*, *> -> {
                val out = ByteArrayOutputStream()
                out.write(0xE0 + minOf(data.size, 0x0F))
                for ((k, v) in data.entries) {
                    out.write(packNode(k, objectList))
                    out.write(packNode(v, objectList))
                }
                if (data.size >= 0x0F) out.write(0x03)
                out.toByteArray()
            }
            else -> throw IllegalArgumentException("Unsupported OPACK type: ${data::class.java.name}")
        }

        val key = ByteKey(packed)
        val existingIdx = objectList.indexOf(key)
        if (existingIdx >= 0) {
            packed = when {
                existingIdx < 0x21 -> byteArrayOf((0xA0 + existingIdx).toByte())
                existingIdx <= 0xFF -> byteArrayOf(0xC1.toByte(), existingIdx.toByte())
                existingIdx <= 0xFFFF -> lePrefixed(0xC2, existingIdx.toLong(), 2)
                else -> lePrefixed(0xC3, existingIdx.toLong(), 4)
            }
        } else if (packed.size > 1) {
            objectList.add(key)
        }
        return packed
    }

    private fun packInt(v: Long): ByteArray = when {
        v in 0L until 0x28L -> byteArrayOf((v + 8L).toByte())
        v in 0L..0xFFL -> lePrefixed(0x30, v, 1)
        v in 0L..0xFFFFL -> lePrefixed(0x31, v, 2)
        v in 0L..0xFFFFFFFFL -> lePrefixed(0x32, v, 4)
        else -> lePrefixed(0x33, v, 8)
    }

    private fun packString(s: String): ByteArray {
        val raw = s.encodeToByteArray()
        val len = raw.size
        val out = ByteArrayOutputStream(len + 5)
        when {
            len <= 0x20 -> out.write(0x40 + len)
            len <= 0xFF -> out.write(lePrefixed(0x61, len.toLong(), 1))
            len <= 0xFFFF -> out.write(lePrefixed(0x62, len.toLong(), 2))
            len <= 0xFFFFFF -> out.write(lePrefixed(0x63, len.toLong(), 3))
            else -> out.write(lePrefixed(0x64, len.toLong(), 4))
        }
        out.write(raw)
        return out.toByteArray()
    }

    private fun packBytes(raw: ByteArray): ByteArray {
        val len = raw.size
        val out = ByteArrayOutputStream(len + 9)
        when {
            len <= 0x20 -> out.write(0x70 + len)
            len <= 0xFF -> out.write(lePrefixed(0x91, len.toLong(), 1))
            len <= 0xFFFF -> out.write(lePrefixed(0x92, len.toLong(), 2))
            else -> out.write(lePrefixed(0x93, len.toLong(), 4))
        }
        out.write(raw)
        return out.toByteArray()
    }

    private fun lePrefixed(tag: Int, value: Long, byteCount: Int): ByteArray {
        val out = ByteArray(1 + byteCount)
        out[0] = tag.toByte()
        for (i in 0 until byteCount) {
            out[1 + i] = ((value ushr (8 * i)) and 0xFFL).toByte()
        }
        return out
    }

    private class UnpackCursor(
        val data: ByteArray,
        var pos: Int,
        val objectList: MutableList<Any?>,
    ) {
        fun readUByte(): Int {
            if (pos >= data.size) throw IllegalArgumentException("Unexpected EOF in OPACK stream")
            return data[pos++].toInt() and 0xFF
        }

        fun readBytes(n: Int): ByteArray {
            if (n < 0 || pos + n > data.size) throw IllegalArgumentException("Unexpected EOF reading $n OPACK bytes")
            val slice = data.copyOfRange(pos, pos + n)
            pos += n
            return slice
        }

        fun readLeLong(n: Int): Long {
            val raw = readBytes(n)
            var result = 0L
            for (i in 0 until n) {
                result = result or ((raw[i].toLong() and 0xFFL) shl (8 * i))
            }
            return result
        }
    }

    private fun unpackNode(c: UnpackCursor): Any? {
        val tag = c.readUByte()
        var addToTable = true
        val value: Any? = when {
            tag == 0x01 -> { addToTable = false; true }
            tag == 0x02 -> { addToTable = false; false }
            tag == 0x04 -> { addToTable = false; null }
            tag == 0x05 -> {
                val bb = ByteBuffer.wrap(c.readBytes(16)).order(ByteOrder.BIG_ENDIAN)
                UUID(bb.long, bb.long)
            }
            tag == 0x06 -> c.readLeLong(8)
            tag in 0x08..0x2F -> { addToTable = false; (tag - 8).toLong() }
            tag == 0x35 -> ByteBuffer.wrap(c.readBytes(4)).order(ByteOrder.LITTLE_ENDIAN).float.toDouble()
            tag == 0x36 -> ByteBuffer.wrap(c.readBytes(8)).order(ByteOrder.LITTLE_ENDIAN).double
            (tag and 0xF0) == 0x30 -> {
                val nBytes = 1 shl (tag and 0x0F)
                c.readLeLong(nBytes)
            }
            tag in 0x40..0x60 -> c.readBytes(tag - 0x40).decodeToString()
            tag in 0x61..0x64 -> {
                val len = c.readLeLong(tag and 0x0F).toInt()
                c.readBytes(len).decodeToString()
            }
            tag in 0x70..0x90 -> c.readBytes(tag - 0x70)
            tag in 0x91..0x94 -> {
                val lenBytes = 1 shl ((tag and 0x0F) - 1)
                val len = c.readLeLong(lenBytes).toInt()
                c.readBytes(len)
            }
            (tag and 0xF0) == 0xD0 -> {
                addToTable = false
                val count = tag and 0x0F
                val list = mutableListOf<Any?>()
                if (count == 0x0F) {
                    while (c.pos < c.data.size && (c.data[c.pos].toInt() and 0xFF) != 0x03) {
                        list.add(unpackNode(c))
                    }
                    c.readUByte() // consume 0x03 terminator
                } else {
                    repeat(count) { list.add(unpackNode(c)) }
                }
                list
            }
            (tag and 0xF0) == 0xE0 -> {
                addToTable = false
                val count = tag and 0x0F
                val map = linkedMapOf<Any, Any?>()
                if (count == 0x0F) {
                    while (c.pos < c.data.size && (c.data[c.pos].toInt() and 0xFF) != 0x03) {
                        val k = unpackNode(c) ?: throw IllegalArgumentException("Null OPACK map key")
                        val v = unpackNode(c)
                        map[k] = v
                    }
                    c.readUByte() // consume 0x03 terminator
                } else {
                    repeat(count) {
                        val k = unpackNode(c) ?: throw IllegalArgumentException("Null OPACK map key")
                        val v = unpackNode(c)
                        map[k] = v
                    }
                }
                map
            }
            tag in 0xA0..0xC0 -> {
                addToTable = false
                c.objectList[tag - 0xA0]
            }
            tag in 0xC1..0xC4 -> {
                addToTable = false
                val idx = c.readLeLong(tag - 0xC0).toInt()
                c.objectList[idx]
            }
            else -> throw IllegalArgumentException("Unsupported OPACK tag: 0x${tag.toString(16)}")
        }

        if (addToTable && !containsOpValue(c.objectList, value)) {
            c.objectList.add(value)
        }
        return value
    }

    private fun containsOpValue(list: List<Any?>, target: Any?): Boolean = list.any { existing ->
        when {
            existing is ByteArray && target is ByteArray -> existing.contentEquals(target)
            else -> existing == target
        }
    }
}
