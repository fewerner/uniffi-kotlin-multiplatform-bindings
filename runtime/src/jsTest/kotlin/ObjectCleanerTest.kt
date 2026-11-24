import dev.oxikt.runtime.*
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Runnable
import kotlin.test.Test

class ObjectCleanerTest {
    @Test
    fun cleaningRunsTheTaskOnce() {
        var runs = 0
        val cleanable = UniffiCleaner.create().register(Any(), Runnable { runs++ })
        cleanable.clean()
        cleanable.clean()
        runs shouldBe 1
    }
}
