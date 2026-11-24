import dev.oxikt.runtime.*
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlin.test.Test

class ByteBufferTest {
    @Test
    fun byteBufferWritesBigEndian() {
        val bytes = ByteArray(2 + 4 + 8 + 4 + 8)
        ByteBuffer(bytes).apply {
            putShort(0x0102)
            putInt(0x03040506)
            putLong(0x0708090a0b0c0d0eL)
            putFloat(1.0f)
            putDouble(-2.0)
        }
        bytes.toUnsignedList() shouldBe listOf(
            0x01, 0x02,
            0x03, 0x04, 0x05, 0x06,
            0x07, 0x08, 0x09, 0x0a, 0x0b, 0x0c, 0x0d, 0x0e,
            // IEEE 754 single 1.0 and double -2.0
            0x3f, 0x80, 0x00, 0x00,
            0xc0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        )
    }

    @Test
    fun byteBufferReadsWhatItWrote() {
        val bytes = ByteArray(1 + 2 + 4 + 8 + 4 + 8)
        ByteBuffer(bytes).apply {
            put(-1)
            putShort(Short.MIN_VALUE)
            putInt(Int.MIN_VALUE)
            putLong(Long.MIN_VALUE)
            putFloat(Float.NaN)
            putDouble(Double.NEGATIVE_INFINITY)
        }
        ByteBuffer(bytes).apply {
            get() shouldBe (-1).toByte()
            getShort() shouldBe Short.MIN_VALUE
            getInt() shouldBe Int.MIN_VALUE
            getLong() shouldBe Long.MIN_VALUE
            getFloat().isNaN() shouldBe true
            getDouble() shouldBe Double.NEGATIVE_INFINITY
            hasRemaining() shouldBe false
        }
    }

    @Test
    fun byteBufferStopsAtItsLimit() {
        val buf = ByteBuffer(ByteArray(8), limit = 3)
        shouldThrow<IndexOutOfBoundsException> { buf.getInt() }
    }
}
