package syzygy.projection

import androidx.appstate.transform.testing.transformTest
import androidx.appstate.transform.transform
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
import syzygy.projection.ProjectionCompositionTest.Row
import syzygy.projection.ProjectionCompositionTest.RowGraph
import syzygy.syzygy

class ProjectionConcurrencyTest {
    private class Value(val id: Int, private val onCompare: () -> Unit = {}) {
        override fun hashCode() = id
        override fun equals(other: Any?): Boolean {
            onCompare()
            return other is Value && other.id == id
        }
    }

    @Test
    fun concurrentReplacementDuringFirstLookupRendersOnlyTheNewGraph() = transformTest {
        val host = ProjectionHost()
        val current = mutableStateOf<Value?>(null)
        val rendered = mutableListOf<Int>()
        val comparing = CountDownLatch(1)
        val published = CountDownLatch(1)
        val uiThread = Thread.currentThread()
        val first = Value(1)
        val equal = Value(1) {
            // Pause within the UI's equality lookup, after Project has started.
            if (Thread.currentThread() === uiThread) {
                comparing.countDown()
                check(published.await(5, TimeUnit.SECONDS))
            }
        }
        fun graph(id: Int) = object : ProjectionRegistry {
            override val projectionHost = host
            override val projections: Map<KClass<*>, Lazy<Projection<*>>> = mapOf(
                Value::class to lazy {
                    check(id == 2) { "Initialized the retired graph's renderer" }
                    object : Projection<Value> {
                        @Composable override fun project(output: Value, modifier: Modifier) {
                            SideEffect { rendered += output.id }
                        }
                    }
                },
            )
        }
        withComposition { presenter ->
            fun present(row: Value) {
                presenter.setContent {
                    val output = syzygy(row.id, createGraph = { graph(row.id) }) { row }
                    SideEffect { current.value = output }
                }
            }
            present(first)
            present(equal)
            assertSame(first, current.value)
            val replace = FutureTask {
                check(comparing.await(5, TimeUnit.SECONDS))
                try {
                    present(Value(2))
                } finally {
                    published.countDown()
                }
            }
            thread { replace.run() }
            try {
                transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
                    host.Project(checkNotNull(current.value))
                }
                advance()
                assertEquals(listOf(2), rendered)
            } finally {
                replace.get(6, TimeUnit.SECONDS)
            }
        }
    }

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
