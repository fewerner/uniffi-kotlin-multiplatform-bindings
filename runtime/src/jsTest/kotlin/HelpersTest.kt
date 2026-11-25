import dev.oxikt.runtime.*
import io.kotest.matchers.shouldBe
import org.khronos.webgl.Uint8Array
import kotlin.test.Test

class HelpersTest {
    @Test
    fun successfulCallbacksReturnTheirValueAsPointee() {
        val result = uniffiJsResult(UniffiRustCallStatus(), 42)
        (result.pointee as Int) shouldBe 42
        (result.code == undefined) shouldBe true
    }

    @Test
    fun failedCallbacksReturnTheirStatus() {
        val status = UniffiRustCallStatus()
        uniffiTraitInterfaceCall(status, { throw IllegalStateException("boom") }, { _: Unit -> })
        val result = uniffiJsResult(status, null)
        (result.code as Int) shouldBe 2
        FfiConverterString.lift((result.errorBuf as Uint8Array).uniffiToRustBuffer()) shouldBe "IllegalStateException: boom"
    }
}
