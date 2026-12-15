import dev.oxikt.runtime.*
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFailsWith

class WorkerStartTest {
    @Test
    fun aWorkerWhoseScriptDoesNotLoadSaysSo() = runTest {
        val error = assertFailsWith<InternalException> {
            // A plain string, so that webpack doesn't try to bundle the missing script.
            uniffiStartWasmWorker("missing-worker", js("({})")) {
                js("new Worker('/does-not-exist.mjs', { type: 'module' })")
            }
        }
        error.message shouldContain "didn't load"
    }
}
