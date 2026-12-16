package syzygy.projection

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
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

    @Test
    fun aConcurrentUiSeesOneOwnerDuringAnInstanceSwap() = checkSwap(replaceGraphs = false)

    @Test
    fun aConcurrentUiCanStillUseTheOldGraphsUntilTheirReplacementsCommit() = checkSwap(replaceGraphs = true)

    private fun checkSwap(replaceGraphs: Boolean) {
        val host = ProjectionHost()
        val a = Row()
        val b = Row()
        val rendered = mutableListOf<String>()
        val closed = mutableListOf<String>()
        fun graph(id: String) = RowGraph(host, lazy {
            object : Projection<Row> {
                @Composable override fun project(output: Row, modifier: Modifier) {
                    SideEffect { rendered += id }
                }
            }
        }) { closed += id }
        fun renderOnAnotherThread(): Result<String> {
            val read = FutureTask {
                runCatching {
                    rendered.clear()
                    withComposition { ui -> ui.setContent { host.Project(b) } }
                    rendered.single()
                }
            }
            thread { read.run() }
            return read.get(5, TimeUnit.SECONDS)
        }
        var mid: Result<String>? = null
        withComposition { presenter ->
            fun present(swap: Boolean) {
                presenter.setContent {
                    val visit = replaceGraphs && swap
                    val left = syzygy(visit, createGraph = { graph("left") }) { if (swap) b else a }
                    DisposableEffect(swap) {
                        if (swap) mid = renderOnAnotherThread()
                        onDispose {}
                    }
                    val right = syzygy(visit, createGraph = { graph("right") }) { if (swap) a else b }
                    check(left !== right)
                }
            }
            present(false)
            assertEquals("right", renderOnAnotherThread().getOrThrow())
            present(true)
            assertEquals("left", renderOnAnotherThread().getOrThrow())
            assertEquals("right", checkNotNull(mid).getOrThrow())
            if (replaceGraphs) assertEquals(listOf("left", "right"), closed.sorted())
            else assertTrue(closed.isEmpty())
            presenter.setContent {}
            assertFailsWith<IllegalStateException> { renderOnAnotherThread().getOrThrow() }
        }
    }
}
