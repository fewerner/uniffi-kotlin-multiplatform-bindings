import dev.oxikt.runtime.*
import io.kotest.matchers.shouldBe
import org.khronos.webgl.set
import kotlin.test.Test

class RustBufferTest {
    @Test
    fun rustBufferViewsShareTheirBytes() {
        val data = byteArrayOf(1, 2, 3, 4)
        val view = RustBuffer(data, 3).uniffiToUint8Array()
        view.toList() shouldBe listOf(1, 2, 3)
        view[0] = 9
        data[0] shouldBe 9.toByte()

        val back = view.uniffiToRustBuffer()
        back.len shouldBe 3L
        back.asByteBuffer()!!.get(3).toList() shouldBe listOf<Byte>(9, 2, 3)
    }
}
