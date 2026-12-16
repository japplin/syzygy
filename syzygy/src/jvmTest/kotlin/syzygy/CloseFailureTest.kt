package syzygy

import androidx.appstate.transform.testing.transformTest
import dev.zacsweers.metro.ExperimentalMetroApi
import dev.zacsweers.metro.ExperimentalMetroCoroutinesApi
import dev.zacsweers.metro.SuspendCloseableGraph
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineExceptionHandler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CloseFailureTest {
    @OptIn(ExperimentalMetroApi::class, ExperimentalMetroCoroutinesApi::class)
    @Test
    fun metroFailureReleasesParentAndReachesTheCleanupHandlerOnce() = transformTest {
        val events = mutableListOf<String>()
        val handler = CoroutineExceptionHandler { _, error -> events += error.message.orEmpty() }
        val parent = GraphLifetime(AutoCloseable { events += "parent" }, null, testDispatcher)
        val graph = object : SuspendCloseableGraph {
            override suspend fun close() {
                events += "child"
                error("cleanup failed")
            }
        }
        val child = GraphLifetime(graph, parent, testDispatcher + handler)
        parent.onRetired()
        child.onRetired()
        advance()
        assertEquals(listOf("child", "parent", "cleanup failed"), events)
    }

    @Test
    fun closingAHoldPropagatesChildFailureAndSuppressesParentFailure() {
        val parent = GraphLifetime(AutoCloseable { error("parent failed") }, null, EmptyCoroutineContext)
        val child = GraphLifetime(AutoCloseable { error("child failed") }, parent, EmptyCoroutineContext)
        val hold = child.retainGraph()
        child.onRetired()
        parent.onRetired()
        val failure = assertThrows(IllegalStateException::class.java) { hold.close() }
        assertEquals("child failed", failure.message)
        assertEquals("parent failed", failure.suppressedExceptions.single().message)
        hold.close()
    }
}
