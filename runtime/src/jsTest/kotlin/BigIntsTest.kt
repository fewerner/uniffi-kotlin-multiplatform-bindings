import dev.oxikt.runtime.*
import io.kotest.matchers.shouldBe
import kotlin.test.Test

class BigIntsTest {
    private val edgeLongs = listOf(0L, 1L, -1L, 1L shl 32, (1L shl 32) - 1, -(1L shl 32), Long.MAX_VALUE, Long.MIN_VALUE)

    @Test
    fun longsBecomeBigIntsWithTheSameValue() {
        for (value in edgeLongs) {
            bigIntToString(value.uniffiToBigInt()) shouldBe value.toString()
        }
    }

    @Test
    fun bigIntsBecomeLongsWithTheSameValue() {
        for (value in edgeLongs) {
            bigIntOf(value.toString()).uniffiToLong() shouldBe value
        }
    }
}
