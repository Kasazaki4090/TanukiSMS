package io.github.tanukisms.ipc

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Little-endian binary frame codec matching Docs_and_Specs/IPC_PROTOCOL.md:
 *   magic (4B: 0x544E4B53) | cmd (2B) | flags (2B) | payload_len (4B) | UTF-8 JSON payload
 */
data class IpcFrame(
    val cmd: UShort,
    val flags: UShort = 0u,
    val payload: ByteArray,
) {
    val payloadText: String
        get() = payload.toString(Charsets.UTF_8)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is IpcFrame) return false
        return cmd == other.cmd && flags == other.flags && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = cmd.hashCode()
        result = 31 * result + flags.hashCode()
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

object IpcFrameCodec {
    private const val HEADER_SIZE = 12

    fun writeFrame(output: OutputStream, cmd: UShort, jsonPayload: String, flags: UShort = 0u) {
        val bytes = jsonPayload.toByteArray(Charsets.UTF_8)
        require(bytes.size <= IpcConstants.MAX_PAYLOAD_BYTES) {
            "IPC payload exceeds max size (${bytes.size} > ${IpcConstants.MAX_PAYLOAD_BYTES})"
        }
        val header = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(IpcConstants.FRAME_MAGIC)
        header.putShort(cmd.toShort())
        header.putShort(flags.toShort())
        header.putInt(bytes.size)
        output.write(header.array())
        output.write(bytes)
        output.flush()
    }

    fun readFrame(input: InputStream): IpcFrame {
        val headerBytes = readFully(input, HEADER_SIZE)
        val header = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = header.int
        require(magic == IpcConstants.FRAME_MAGIC) {
            "Invalid IPC frame magic: 0x${magic.toUInt().toString(16)}"
        }
        val cmd = header.short.toUShort()
        val flags = header.short.toUShort()
        val length = header.int
        require(length in 0..IpcConstants.MAX_PAYLOAD_BYTES) {
            "Invalid IPC payload length: $length"
        }
        val payload = readFully(input, length)
        return IpcFrame(cmd = cmd, flags = flags, payload = payload)
    }

    private fun readFully(input: InputStream, size: Int): ByteArray {
        val buffer = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val read = input.read(buffer, offset, size - offset)
            if (read < 0) throw EOFException("Unexpected EOF while reading IPC frame ($offset/$size)")
            offset += read
        }
        return buffer
    }
}
