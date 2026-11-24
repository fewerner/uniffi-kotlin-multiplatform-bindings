package dev.oxikt.runtime

/**
 * A big-endian cursor over the first [limit] bytes of [bytes], with the subset of
 * `java.nio.ByteBuffer` the converters use.
 */
class ByteBuffer(private val bytes: ByteArray, private val limit: Int = bytes.size) {
    private var position = 0

    fun limit() = limit

    fun position() = position

    fun hasRemaining() = position < limit

    private fun advance(count: Int): Int {
        if (count > limit - position) {
            throw IndexOutOfBoundsException("need $count bytes at $position, but the limit is $limit")
        }
        val start = position
        position += count
        return start
    }

    fun get(): Byte = bytes[advance(1)]

    fun get(bytesToRead: Int): ByteArray {
        val start = advance(bytesToRead)
        return bytes.copyOfRange(start, start + bytesToRead)
    }

    fun getShort(): Short {
        val i = advance(2)
        return ((bytes[i].toInt() and 0xff shl 8) or (bytes[i + 1].toInt() and 0xff)).toShort()
    }

    fun getInt(): Int {
        val i = advance(4)
        return (bytes[i].toInt() and 0xff shl 24) or
            (bytes[i + 1].toInt() and 0xff shl 16) or
            (bytes[i + 2].toInt() and 0xff shl 8) or
            (bytes[i + 3].toInt() and 0xff)
    }

    fun getLong(): Long {
        val high = getInt().toLong()
        val low = getInt().toLong() and 0xffffffffL
        return (high shl 32) or low
    }

    fun getFloat(): Float = Float.fromBits(getInt())

    fun getDouble(): Double = Double.fromBits(getLong())

    fun put(value: Byte) {
        bytes[advance(1)] = value
    }

    fun put(src: ByteArray) {
        src.copyInto(bytes, advance(src.size))
    }

    fun putShort(value: Short) {
        val i = advance(2)
        val v = value.toInt()
        bytes[i] = (v shr 8).toByte()
        bytes[i + 1] = v.toByte()
    }

    fun putInt(value: Int) {
        val i = advance(4)
        bytes[i] = (value shr 24).toByte()
        bytes[i + 1] = (value shr 16).toByte()
        bytes[i + 2] = (value shr 8).toByte()
        bytes[i + 3] = value.toByte()
    }

    fun putLong(value: Long) {
        putInt((value ushr 32).toInt())
        putInt(value.toInt())
    }

    fun putFloat(value: Float) {
        putInt(value.toRawBits())
    }

    fun putDouble(value: Double) {
        putLong(value.toRawBits())
    }
}
