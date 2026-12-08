import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ConsumerTest {
    @Test
    fun theLibraryFindsItsFilesNextToTheConsumersJs() = runTest {
        assertEquals(5u, addInRust(2u, 3u))
    }

    @Test
    fun startingTheLibraryAgainWaitsForTheSameWorker() = runTest {
        assertEquals(listOf(3u, 7u), listOf(addInRust(1u, 2u), addInRust(3u, 4u)))
    }
}
