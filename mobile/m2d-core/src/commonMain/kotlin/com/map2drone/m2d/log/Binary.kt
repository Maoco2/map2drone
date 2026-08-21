package com.map2drone.m2d.log

/** Growable big-endian byte builder (common code, no platform APIs). */
class ByteArrayBuilder(initialCapacity: Int = 4096) {
    private var buffer = ByteArray(initialCapacity)
    var size: Int = 0
        private set

    fun writeByte(value: Int) {
        ensure(1)
        buffer[size++] = (value and 0xFF).toByte()
    }

    fun writeBytes(bytes: ByteArray) {
        ensure(bytes.size)
        bytes.copyInto(buffer, size)
        size += bytes.size
    }

    fun writeU16(value: Int) {
        writeByte(value ushr 8)
        writeByte(value)
    }

    fun writeU32(value: Int) {
        writeByte(value ushr 24)
        writeByte(value ushr 16)
        writeByte(value ushr 8)
        writeByte(value)
    }

    fun writeU64(value: Long) {
        writeByte((value ushr 56).toInt())
        writeByte((value ushr 48).toInt())
        writeByte((value ushr 40).toInt())
        writeByte((value ushr 32).toInt())
        writeByte((value ushr 24).toInt())
        writeByte((value ushr 16).toInt())
        writeByte((value ushr 8).toInt())
        writeByte(value.toInt())
    }

    fun writeF64(value: Double) = writeU64(value.toBits())

    /** Overwrite two bytes at an absolute position without changing size. */
    fun patchU16At(position: Int, value: Int) {
        require(position + 2 <= size) { "patch out of bounds" }
        buffer[position] = (value ushr 8).toByte()
        buffer[position + 1] = value.toByte()
    }

    fun toByteArray(): ByteArray = buffer.copyOf(size)

    private fun ensure(extra: Int) {
        if (size + extra > buffer.size) {
            buffer = buffer.copyOf(maxOf(buffer.size * 2, size + extra))
        }
    }
}

/** Sequential big-endian byte reader (common code, no platform APIs). */
class ByteArrayReader(private val bytes: ByteArray) {
    var position: Int = 0
        private set

    val remaining: Int get() = bytes.size - position

    fun hasRemaining(): Boolean = position < bytes.size

    fun readByte(): Int {
        require(position < bytes.size) { "buffer underflow" }
        return bytes[position++].toInt() and 0xFF
    }

    fun readU16(): Int {
        val hi = readByte()
        val lo = readByte()
        return (hi shl 8) or lo
    }

    fun readU32(): Int {
        val b0 = readByte()
        val b1 = readByte()
        val b2 = readByte()
        val b3 = readByte()
        return (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
    }

    fun readU64(): Long {
        var result = 0L
        repeat(8) { result = (result shl 8) or readByte().toLong() }
        return result
    }

    fun readF64(): Double = Double.fromBits(readU64())

    fun readBytes(count: Int): ByteArray {
        require(position + count <= bytes.size) { "buffer underflow" }
        val out = bytes.copyOfRange(position, position + count)
        position += count
        return out
    }

    /** Reads a NUL-terminated UTF-8 string (empty at end-of-buffer). */
    fun readCString(): String {
        val out = mutableListOf<Byte>()
        while (true) {
            if (position >= bytes.size) break
            val b = readByte()
            if (b == 0) break
            out.add(b.toByte())
        }
        return out.toByteArray().decodeToString()
    }
}