package com.opensro.core.protocol

data class WireFrame(
    val opcode: Int,
    val payload: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WireFrame) return false
        return opcode == other.opcode && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int = 31 * opcode + payload.contentHashCode()
}

data class WelcomeMessage(
    val resumed: Boolean,
    val sessionId: Long,
    val resumeToken: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WelcomeMessage) return false
        return resumed == other.resumed &&
            sessionId == other.sessionId &&
            resumeToken.contentEquals(other.resumeToken)
    }

    override fun hashCode(): Int {
        var result = resumed.hashCode()
        result = 31 * result + sessionId.hashCode()
        result = 31 * result + resumeToken.contentHashCode()
        return result
    }
}

sealed class EnterWorldResult {
    data class Accepted(val jsonText: String) : EnterWorldResult()
    data class Rejected(val nativeErrorCode: Long) : EnterWorldResult()
}

object TransportCodec {
    fun encodeFrame(frame: WireFrame): ByteArray {
        require(frame.opcode in 0..65535) { "Invalid opcode: ${frame.opcode}" }
        require(frame.payload.size + 2 <= ProtocolConstants.MAX_CLIENT_FRAME_BYTES) {
            "Outbound frame exceeds limit: ${frame.payload.size + 2}"
        }
        val writer = BinaryWriter(frame.payload.size + 2)
        writer.writeU16(frame.opcode)
        writer.writeBytes(frame.payload)
        return writer.toByteArray()
    }

    fun decodeFrame(bytes: ByteArray): WireFrame {
        if (bytes.size < 2 || bytes.size > ProtocolConstants.MAX_SERVER_FRAME_BYTES) {
            throw ProtocolDecodeException("Invalid inbound frame length: ${bytes.size}")
        }
        val reader = BinaryReader(bytes)
        val opcode = reader.readU16()
        val payload = bytes.copyOfRange(2, bytes.size)
        return WireFrame(opcode, payload)
    }

    fun encodeHello(
        admissionToken: String,
        resumeToken: ByteArray = ByteArray(0),
        lastAppliedPosition: Long = 0L,
    ): WireFrame {
        val ticketBytes = admissionToken.toByteArray(Charsets.UTF_8)
        require(ticketBytes.isNotEmpty() && ticketBytes.size <= 512) {
            "Invalid admission ticket length: ${ticketBytes.size}"
        }
        require(resumeToken.isEmpty() || resumeToken.size == 16) {
            "Invalid resume token length: ${resumeToken.size}"
        }
        val writer = BinaryWriter(4 + resumeToken.size + ticketBytes.size + if (resumeToken.isNotEmpty()) 4 else 0)
        writer.writeU8(ProtocolConstants.ENVELOPE_VERSION.toInt())
        writer.writeU8(resumeToken.size)
        writer.writeBytes(resumeToken)
        writer.writeU16(ticketBytes.size)
        writer.writeBytes(ticketBytes)
        if (resumeToken.isNotEmpty()) {
            writer.writeU32(lastAppliedPosition and 0xFFFFFFFFL)
        }
        return WireFrame(Opcodes.OP_HELLO, writer.toByteArray())
    }

    fun decodeWelcome(payload: ByteArray): WelcomeMessage {
        if (payload.size != 27) {
            throw ProtocolDecodeException("Invalid WELCOME length: ${payload.size}")
        }
        val reader = BinaryReader(payload)
        val version = reader.readU8()
        val resumedFlag = reader.readU8()
        if (version != ProtocolConstants.ENVELOPE_VERSION.toInt() || resumedFlag > 1) {
            throw ProtocolDecodeException("Unsupported WELCOME header: version=$version resumed=$resumedFlag")
        }
        val sessionId = reader.readU64()
        val tokenLen = reader.readU8()
        if (tokenLen != 16) {
            throw ProtocolDecodeException("Unexpected resume token length: $tokenLen")
        }
        val resumeToken = reader.readBytes(16)
        return WelcomeMessage(
            resumed = resumedFlag == 1,
            sessionId = sessionId,
            resumeToken = resumeToken,
        )
    }

    fun encodeEnterWorld(
        division: String,
        character: String,
        admissionToken: String,
        sessionConstants: String = "",
    ): WireFrame {
        val divBytes = division.toByteArray(Charsets.UTF_8)
        val charBytes = character.toByteArray(Charsets.UTF_8)
        val tokenBytes = admissionToken.toByteArray(Charsets.UTF_8)
        val constBytes = sessionConstants.toByteArray(Charsets.UTF_8)
        require(tokenBytes.isNotEmpty() && tokenBytes.size <= 512) { "Invalid enterworld token length" }
        require(constBytes.size <= 128) { "Session constants digest too long" }

        val writer = BinaryWriter(64 + tokenBytes.size)
        writer.writeU16(divBytes.size)
        writer.writeBytes(divBytes)
        writer.writeU16(charBytes.size)
        writer.writeBytes(charBytes)
        writer.writeU16(tokenBytes.size)
        writer.writeBytes(tokenBytes)
        if (constBytes.isNotEmpty()) {
            writer.writeU16(constBytes.size)
            writer.writeBytes(constBytes)
        }
        return WireFrame(Opcodes.OP_ENTER_WORLD, writer.toByteArray())
    }

    fun decodeEnterWorldResult(payload: ByteArray): EnterWorldResult {
        if (payload.size < 9) {
            throw ProtocolDecodeException("Truncated EnterWorld result: ${payload.size}")
        }
        val reader = BinaryReader(payload)
        val ok = reader.readU8()
        val nativeErrorCode = reader.readU32()
        val jsonLen = reader.readU32().toInt()
        if (ok != 1) {
            return EnterWorldResult.Rejected(nativeErrorCode)
        }
        if (jsonLen < 0 || reader.remaining != jsonLen) {
            throw ProtocolDecodeException("Invalid EnterWorld result length: expected=$jsonLen remaining=${reader.remaining}")
        }
        val jsonBytes = reader.readBytes(jsonLen)
        return EnterWorldResult.Accepted(String(jsonBytes, Charsets.UTF_8))
    }

    fun encodeStreamAck(position: Long): WireFrame {
        val writer = BinaryWriter(4)
        writer.writeU32(position and 0xFFFFFFFFL)
        return WireFrame(Opcodes.OP_STREAM_ACK, writer.toByteArray())
    }

    fun encodeTransportReport(reason: Int = 0): WireFrame {
        require(reason in 0..4) { "Invalid fallback reason: $reason" }
        return WireFrame(Opcodes.OP_TRANSPORT_REPORT, byteArrayOf(1, reason.toByte()))
    }

    fun encodePing(token: ByteArray = ByteArray(0)): WireFrame = WireFrame(Opcodes.OP_PING, token)

    fun encodePong(token: ByteArray): WireFrame = WireFrame(Opcodes.OP_PONG, token)

    fun encodeBye(reason: Int = 0): WireFrame = WireFrame(Opcodes.OP_BYE, byteArrayOf(reason.toByte()))
}
