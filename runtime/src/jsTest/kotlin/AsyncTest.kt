import dev.oxikt.runtime.*
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.js.Promise
import kotlin.test.Test
import kotlin.test.assertFailsWith

class AsyncTest {
    @Test
    fun theCompletedValueIsLifted() = runTest {
        val result = uniffiRustCallAsyncEntry(
            startEntry = { _, _ -> Promise { resolve, _ -> setTimeout({ resolve(42) }, 0) } },
            liftFunc = { value: Int -> value * 2 },
            errorHandler = UniffiNullRustCallStatusErrorHandler,
        )
        result shouldBe 84
    }

    @Test
    fun aFailedCallStatusThrows() = runTest {
        assertFailsWith<InternalException> {
            uniffiRustCallAsyncEntry(
                startEntry = { status, _ ->
                    status.code = UNIFFI_CALL_ERROR
                    Promise.resolve(0)
                },
                liftFunc = { value: Int -> value },
                errorHandler = UniffiNullRustCallStatusErrorHandler,
            )
        }
    }

    @Test
    fun cancellingTheCallAbortsTheSignal() = runTest {
        val started = CompletableDeferred<dynamic>()
        val call = launch {
            uniffiRustCallAsyncEntry(
                startEntry = { _, signal ->
                    started.complete(signal)
                    Promise<Int> { _, _ -> }
                },
                liftFunc = { value: Int -> value },
                errorHandler = UniffiNullRustCallStatusErrorHandler,
            )
        }
        val signal = started.await()
        signal.aborted as Boolean shouldBe false
        call.cancel()
        yield()
        signal.aborted as Boolean shouldBe true
    }
}
