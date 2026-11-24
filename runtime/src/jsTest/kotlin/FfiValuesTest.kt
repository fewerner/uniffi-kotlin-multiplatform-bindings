import dev.oxikt.runtime.*
import io.kotest.matchers.shouldBe
import kotlin.test.Test

private val undefined: dynamic = js("undefined")

class FfiValuesTest {
    @Test
    fun failedCallsLiftToDefaults() {
        uniffiJsToByte(undefined) shouldBe 0.toByte()
        uniffiJsToShort(undefined) shouldBe 0.toShort()
        uniffiJsToInt(undefined) shouldBe 0
        uniffiJsToLong(undefined) shouldBe 0L
        uniffiJsToFloat(undefined) shouldBe 0.0f
        uniffiJsToDouble(undefined) shouldBe 0.0
        uniffiJsToRustBuffer(undefined).len shouldBe 0L
    }

    @Test
    fun valuesLiftToTheirKotlinTypes() {
        // The player returns a u8 of 255 as the number 255; its bits are the Byte -1.
        uniffiJsToByte(255) shouldBe (-1).toByte()
        uniffiJsToShort(65535) shouldBe (-1).toShort()
        uniffiJsToInt(-7) shouldBe -7
        uniffiJsToLong(bigIntOf("-9223372036854775808")) shouldBe Long.MIN_VALUE
        uniffiJsToDouble(0.5) shouldBe 0.5
        uniffiJsToRustBuffer(utf8Of("hi")).uniffiToUint8Array().toList() shouldBe utf8Of("hi").toList()
    }
}
