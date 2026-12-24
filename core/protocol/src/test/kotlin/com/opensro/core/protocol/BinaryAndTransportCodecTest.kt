package com.opensro.core.protocol

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BinaryAndTransportCodecTest {
    @Test
    fun `little endian reader and writer round trip primitives and strings`() {
        val w = BinaryWriter()
        w.writeU8(0xAB)
        w.writeU16(0xBEEF)
        w.writeI16(-123)
        w.writeU32(0x12345678L)
        w.writeF32(125.5f)
        w.writeUtf8String("Jangan")

        val r = BinaryReader(w.toByteArray())
        assertEquals(0xAB, r.readU8())
        assertEquals(0xBEEF, r.readU16())
        assertEquals(-123, r.readI16())
        assertEquals(0x12345678L, r.readU32())
        assertEquals(125.5f, r.readF32())
        assertEquals("Jangan", r.readUtf8String())
        assertEquals(0, r.remaining)
    }

    @Test
    fun `hello and welcome encode and decode exact envelope v2 format`() {
        val resume = ByteArray(16) { (it + 1).toByte() }
        val hello = TransportCodec.encodeHello("ticket-abc", resumeToken = resume, lastAppliedPosition = 42L)
        assertEquals(Opcodes.OP_HELLO, hello.opcode)
        val wire = TransportCodec.encodeFrame(hello)
        val parsed = TransportCodec.decodeFrame(wire)
        assertEquals(Opcodes.OP_HELLO, parsed.opcode)

        val r = BinaryReader(parsed.payload)
        assertEquals(2, r.readU8()) // version 2
        assertEquals(16, r.readU8()) // resume token len
        assertContentEquals(resume, r.readBytes(16))
        assertEquals("ticket-abc", r.readUtf8String())
        assertEquals(42L, r.readU32())

        val welcomePayload = BinaryWriter().apply {
            writeU8(2)
            writeU8(1)
            writeBytes(ByteArray(8) { it.toByte() })
            writeU8(16)
            writeBytes(resume)
        }.toByteArray()
        val welcome = TransportCodec.decodeWelcome(welcomePayload)
        assertTrue(welcome.resumed)
        assertContentEquals(resume, welcome.resumeToken)
    }

    @Test
    fun `enterWorld encode and enterWorldResult decode both accept and reject`() {
        val frame = TransportCodec.encodeEnterWorld("global-official", "Hero", "token123")
        assertEquals(Opcodes.OP_ENTER_WORLD, frame.opcode)
        val r = BinaryReader(frame.payload)
        assertEquals("global-official", r.readUtf8String())
        assertEquals("Hero", r.readUtf8String())
        assertEquals("token123", r.readUtf8String())

        val jsonText = """{"v":1}"""
        val okPayload = BinaryWriter().apply {
            writeU8(1)
            writeU32(0)
            writeU32(jsonText.toByteArray().size.toLong())
            writeBytes(jsonText.toByteArray())
        }.toByteArray()
        val accepted = TransportCodec.decodeEnterWorldResult(okPayload)
        assertTrue(accepted is EnterWorldResult.Accepted)
        assertEquals(jsonText, accepted.jsonText)

        val rejectPayload = BinaryWriter().apply {
            writeU8(0)
            writeU32(0x11)
            writeU32(0)
        }.toByteArray()
        val rejected = TransportCodec.decodeEnterWorldResult(rejectPayload)
        assertEquals(EnterWorldResult.Rejected(0x11L), rejected)
    }

    @Test
    fun `truncated reader throws ProtocolDecodeException`() {
        assertFailsWith<ProtocolDecodeException> {
            BinaryReader(byteArrayOf(0x01)).readU16()
        }
    }
}
