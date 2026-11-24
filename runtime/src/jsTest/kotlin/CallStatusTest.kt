import dev.oxikt.runtime.*
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.khronos.webgl.Uint8Array
import kotlin.test.Test

class CallStatusTest {
    @Test
    fun callStatusReadsWhatThePlayerWrote() {
        val status = UniffiRustCallStatus()
        status.isSuccess() shouldBe true

        status.jsObject.code = 1
        status.jsObject.errorBuf = utf8Of("boom")
        status.isError() shouldBe true
        FfiConverterString.lift(status.errorBuf) shouldBe "boom"
    }

    @Test
    fun callStatusWritesWhatThePlayerReads() {
        val status = UniffiRustCallStatus(UNIFFI_CALL_UNEXPECTED_ERROR, FfiConverterString.lower("boom"))
        (status.jsObject.code as Int) shouldBe 2
        (status.jsObject.errorBuf as Uint8Array).toList() shouldBe utf8Of("boom").toList()
    }

    @Test
    fun panicsBecomeInternalExceptionsWithTheirMessage() {
        val exception = shouldThrow<InternalException> {
            uniffiRustCall { status ->
                status.code = UNIFFI_CALL_UNEXPECTED_ERROR
                status.errorBuf = FfiConverterString.lower("it broke")
            }
        }
        exception.message shouldBe "it broke"
    }
}
