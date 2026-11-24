import dev.oxikt.runtime.*
import io.kotest.assertions.throwables.shouldThrow
import kotlin.test.Test

class LibraryLoaderTest {
    @Test
    fun theBindingsNeedTheLibraryOpenedFirst() {
        shouldThrow<InternalException> { uniffiRegisterWasm("example", "never_opened", "{}") }
    }
}
