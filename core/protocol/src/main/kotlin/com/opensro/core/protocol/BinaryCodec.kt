package com.opensro.core.protocol

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

class ProtocolDecodeException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class BinaryReader(
    private val bytes: ByteArray,
    initialOffset: Int = 0,
    private val endOffset: Int = bytes.size,
) {
    var offset: Int = initialOffset
        private set

    val remaining: Int
        get() = endOffset - offset

    private fun take(count: Int): Int {
        if (count < 0 || offset + count > endOffset) {
            throw ProtocolDecodeException(
                "Truncated packet: need $count bytes at offset $offset (end=$endOffset)",
            )
        }
        val at = offset
        offset += count
        return at
    }

    fun skip(count: Int) {
        take(count)
    }

    fun readU8(): Int = bytes[take(1)].toInt() and 0xFF

    fun readU16(): Int {
        val at = take(2)
        return (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)
    }

    fun readI16(): Int = readU16().toShort().toInt()

    fun readU32(): Long {
        val at = take(4)
        return (bytes[at].toLong() and 0xFFL) or
            ((bytes[at + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[at + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[at + 3].toLong() and 0xFFL) shl 24)
    }

    fun readI32(): Int = readU32().toInt()

    fun readU64(): Long {
        val at = take(8)
        return ByteBuffer.wrap(bytes, at, 8).order(ByteOrder.LITTLE_ENDIAN).long
    }

    fun readF32(): Float {
        val bits = readI32()
        val f = java.lang.Float.intBitsToFloat(bits)
        if (!f.isFinite()) throw ProtocolDecodeException("Non-finite float coordinate")
        return f
    }

    fun readBytes(count: Int): ByteArray {
        val at = take(count)
        return bytes.copyOfRange(at, at + count)
    }

    fun readUtf8String(): String {
        val len = readU16()
        val at = take(len)
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes, at, len)).toString()
        } catch (e: Exception) {
            throw ProtocolDecodeException("Invalid UTF-8 string", e)
        }
    }

    fun readWin1252String(): String {
        val len = readU16()
        if (len == 0) return ""
        val at = take(len)
        return String(bytes, at, len, WINDOWS_1252).substringBefore('\u0000')
    }

    fun readUtf16LeString(charCount: Int): String {
        if (charCount < 0) throw ProtocolDecodeException("Negative UTF-16 length: $charCount")
        val at = take(charCount * 2)
        return String(bytes, at, charCount * 2, Charsets.UTF_16LE)
    }

    fun readAsciiBytesString(): String {
        val len = readU16()
        val at = take(len)
        return buildString(len) {
            for (i in 0 until len) {
                append((bytes[at + i].toInt() and 0xFF).toChar())
            }
        }
    }

    companion object {
        private val WINDOWS_1252: Charset = Charset.forName("windows-1252")
    }
}

class BinaryWriter(initialCapacity: Int = 64) {
    private val out = ByteArrayOutputStream(initialCapacity)

    fun writeU8(value: Int) {
        out.write(value and 0xFF)
    }

    fun writeU16(value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }

    fun writeI16(value: Int) {
        writeU16(value)
    }

    fun writeU32(value: Long) {
        out.write((value and 0xFFL).toInt())
        out.write(((value ushr 8) and 0xFFL).toInt())
        out.write(((value ushr 16) and 0xFFL).toInt())
        out.write(((value ushr 24) and 0xFFL).toInt())
    }

    fun writeF32(value: Float) {
        writeU32(java.lang.Float.floatToRawIntBits(value).toLong() and 0xFFFFFFFFL)
    }

    fun writeBytes(data: ByteArray) {
        out.write(data)
    }

    fun writeUtf8String(text: String) {
        val encoded = text.toByteArray(Charsets.UTF_8)
        require(encoded.size <= 65535) { "UTF-8 string too long: ${encoded.size}" }
        writeU16(encoded.size)
        writeBytes(encoded)
    }

    fun toByteArray(): ByteArray = out.toByteArray()
}
