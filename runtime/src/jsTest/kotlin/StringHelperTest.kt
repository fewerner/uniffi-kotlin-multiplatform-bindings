import dev.oxikt.runtime.*
import io.kotest.matchers.shouldBe
import kotlin.test.Test

class StringHelperTest {
    private val text = "aé€😀"

    @Test
    fun stringsLowerToUtf8() {
        FfiConverterString.lower(text).uniffiToUint8Array().toList() shouldBe utf8Of(text).toList()
    }

    @Test
    fun stringsRoundTripThroughRustBuffers() {
        FfiConverterString.lift(FfiConverterString.lower(text)) shouldBe text

        val buf = RustBufferHelper.allocValue(FfiConverterString.allocationSize(text))
        val writer = buf.asByteBuffer()!!
        FfiConverterString.write(text, writer)
        FfiConverterString.read(ByteBuffer(buf.data!!, writer.position())) shouldBe text
    }

    @Test
    fun loneSurrogatesFitTheBufferTheyAreWrittenTo() {
        val loneSurrogate = "\ud800"
        FfiConverterString.lower(loneSurrogate).uniffiToUint8Array().toList() shouldBe utf8Of(loneSurrogate).toList()
    }
}
