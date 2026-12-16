package syzygy.projection

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import syzygy.projection.ProjectionCompositionTest.Row
import syzygy.projection.ProjectionCompositionTest.RowGraph
import syzygy.syzygy

class ProjectionConcurrencyTest {
    @Test
    fun firstLazyInitializationHoldsGraphThroughConcurrentRetirement() {
        val host = ProjectionHost()
        val row = Row()
        val entered = CountDownLatch(1)
        val retired = CountDownLatch(1)
        val events = CopyOnWriteArrayList<String>()
        val projection = lazy {
            events.add("start")
            entered.countDown()
            check(retired.await(5, TimeUnit.SECONDS))
            events.add("finish")
            object : Projection<Row> {
                @Composable
                override fun project(output: Row, modifier: Modifier) = Unit
            }
        }
        val graph = RowGraph(host, projection) { events.add("close") }
        withComposition { presenter ->
            presenter.setContent {
                val output = syzygy(createGraph = { graph }) { row }
                assertSame(row, output)
            }
            withComposition { ui ->
                val worker = thread {
                    try {
                        if (entered.await(5, TimeUnit.SECONDS)) presenter.dispose()
                    } finally {
                        retired.countDown()
                    }
                }
                try {
                    ui.setContent { host.Project(row) }
                    assertEquals(listOf("start", "finish"), events.toList())
                } finally {
                    worker.join()
                }
            }
            assertEquals(listOf("start", "finish", "close"), events.toList())
        }
    }
}
