import dev.oxikt.runtime.*
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertFailsWith

class UniffiOnceTest {
    @Test
    fun aFailedRunIsRetried() = runTest {
        var runs = 0
        val once = UniffiOnce { if (++runs == 1) error("not open yet") else runs }
        assertFailsWith<IllegalStateException> { once.await() }
        once.await() shouldBe 2
        once.await() shouldBe 2
        runs shouldBe 2
    }

    @Test
    fun overlappingAwaitsShareOneRun() = runTest {
        var runs = 0
        val gate = CompletableDeferred<Unit>()
        val once = UniffiOnce {
            runs++
            gate.await()
            "checked"
        }
        val first = async { once.await() }
        val second = async { once.await() }
        yield()
        gate.complete(Unit)
        first.await() shouldBe "checked"
        second.await() shouldBe "checked"
        runs shouldBe 1
    }
}
