package syzygy

import androidx.appstate.transform.testing.transformTest
import androidx.appstate.transform.transform
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.LocalRetainedValuesStoreProvider
import androidx.compose.runtime.retain.ManagedRetainedValuesStore
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withCompositionLocal
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlinx.coroutines.CoroutineExceptionHandler

class SyzygyTest {
    @Test
    fun rejectsImplicitUnitOnTheFirstComposition() {
        val failure = assertFailsWith<IllegalStateException> {
            compose { syzygy(createGraph = ::Any) {} }
        }
        assertContains(failure.message.orEmpty(), "returned Unit")
    }

    @Test
    fun rejectsUnitInANestedAlignmentAndReleasesBothGraphs() {
        val events = mutableListOf<String>()
        val failure = assertFailsWith<IllegalStateException> {
            compose {
                val state = syzygy(createGraph = { CloseableGraph("root", events) }) {
                    syzygy<CloseableGraph, Any?>(createGraph = { CloseableGraph("child", events) }) { Unit }
                    "parent state"
                }
                assertEquals("parent state", state)
            }
        }
        assertContains(failure.message.orEmpty(), "returned Unit")
        assertEquals(listOf("close child", "close root"), events)
    }

    @Test
    fun reusesGraphsAcrossRecompositionAndReturnsTheLatestValue() = transformTest {
        val created = mutableListOf<Any>()
        var count by mutableStateOf(0)
        val state = transform(initialValue = "", scope = backgroundScope, dispatcher = testDispatcher) {
            syzygy(createGraph = { Any().also(created::add) }) {
                syzygy(createGraph = { Any().also(created::add) }) {
                    "count = $count"
                }
            }
        }

        advance()
        assertEquals("count = 0", state.value)
        val first = created.toList()
        assertEquals(2, first.size)

        count++
        advance()
        assertEquals("count = 1", state.value)
        assertEquals(first, created)
    }

    @Test
    fun retainsRootAndChildAcrossCompositionRemoval() = transformTest {
        val store = ManagedRetainedValuesStore()
        val events = mutableListOf<String>()
        val presented = mutableListOf<Pair<CloseableGraph, CloseableGraph>>()
        var show by mutableStateOf(true)

        try {
            transform(initialValue = Unit, scope = backgroundScope, dispatcher = testDispatcher) {
                if (show) {
                    LocalRetainedValuesStoreProvider(store) {
                        val pair = syzygy(createGraph = { CloseableGraph("root", events) }) { root ->
                            syzygy(createGraph = { CloseableGraph("child", events) }) { child ->
                                root to child
                            }
                        }
                        SideEffect { presented += pair }
                    }
                }
            }

            advance()
            val (root, child) = presented.single()

            show = false
            advance()
            assertEquals(listOf("align root", "align child", "leave child", "leave root"), events)

            show = true
            advance()
            assertEquals(2, presented.size)
            assertSame(root, presented.last().first)
            assertSame(child, presented.last().second)

            show = false
            advance()
            store.dispose()
            assertEquals(listOf("close child", "close root"), events.filter { it.startsWith("close") })
        } finally {
            store.dispose()
        }
    }

    @Test
    fun newFactoryInputsDoNotRedefineAnExistingGraph() = transformTest {
        val created = mutableListOf<String>()
        var name by mutableStateOf("first")
        val state = transform<Pair<String, String>?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            val input = name
            syzygy(createGraph = { input.also(created::add) }) { graph ->
                input to graph
            }
        }

        advance()
        assertEquals("first" to "first", state.value)
        name = "second"
        advance()
        assertEquals("second" to "first", state.value)
        assertEquals(listOf("first"), created)
    }

    @Test
    fun replacingTheFactoryKeepsTheGraphUntilTheKeyChanges() = transformTest {
        val events = mutableListOf<String>()
        val first = { CloseableGraph("first", events) }
        val second = { CloseableGraph("second", events) }
        var useSecond by mutableStateOf(false)
        var version by mutableStateOf(0)
        val state = transform<CloseableGraph?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            syzygy(version, if (useSecond) second else first) { it }
        }

        advance()
        val original = checkNotNull(state.value)
        useSecond = true
        advance()
        assertSame(original, state.value)
        assertEquals(listOf("align first"), events)

        version++
        advance()
        assertEquals(listOf("align first", "leave first", "close first", "align second"), events)
    }

    @Test
    fun rememberReusesAValueUntilTheSyzygyKeyChanges() = transformTest {
        data class Graph(val name: String)
        val first = Graph("graph")
        val second = first.copy()
        val calculations = mutableListOf<Any>()
        var step by mutableStateOf(0)
        val state = transform<Pair<Int, Int>?>(
            initialValue = null,
            scope = backgroundScope,
            dispatcher = testDispatcher,
        ) {
            val useFirst = step < 2
            syzygy(key = useFirst, createGraph = { if (useFirst) first else second }) { graph ->
                val value = remember {
                    calculations += graph
                    calculations.size
                }
                step to value
            }
        }

        advance()
        assertEquals(0 to 1, state.value)
        assertSame(first, calculations.single())

        step = 1
        advance()
        assertEquals(1 to 1, state.value)

        step = 2
        advance()
        assertEquals(2 to 2, state.value)
        assertSame(second, calculations.last())
    }

    @Test
    fun replacingAParentKeyDisposesChildAlignmentBeforeClosingTheParent() = transformTest {
        var rootKey by mutableStateOf("first")
        val events = mutableListOf<String>()
        val state = transform(initialValue = "", scope = backgroundScope, dispatcher = testDispatcher) {
            val key = rootKey
            syzygy(key, createGraph = { CloseableGraph(key, events) }) {
                syzygy(createGraph = { CloseableGraph("$key child", events) }) {
                    key
                }
            }
        }

        advance()
        assertEquals("first", state.value)
        assertEquals(listOf("align first", "align first child"), events)

        rootKey = "second"
        advance()
        assertEquals("second", state.value)
        assertEquals(
            listOf(
                "align first",
                "align first child",
                "leave first child",
                "close first child",
                "leave first",
                "close first",
                "align second",
                "align second child",
            ),
            events,
        )
    }

    @Test
    fun strategyCanEnterAChildBeforeContentRuns() {
        val child = Any()
        val root = object : AlignmentStrategy {
            @Composable
            override fun <Result> align(
                retainGraph: () -> AutoCloseable,
                content: @Composable () -> Result,
            ): Result {
                assertSame(child, syzygy(createGraph = { child }) { it })
                return content()
            }
        }

        compose {
            val output: String? = syzygy(createGraph = { root }) { graph ->
                assertSame(root, graph)
                null
            }
            assertNull(output)
        }
    }

    @Test
    fun strategiesWrapTheirOwnContentAndProvideScopedComposeLocals() {
        val local = staticCompositionLocalOf<String?> { null }
        val events = mutableListOf<String>()
        class Graph(val name: String) : AlignmentStrategy {
            @Composable
            override fun <Result> align(
                retainGraph: () -> AutoCloseable,
                content: @Composable () -> Result,
            ): Result {
                events += "enter $name"
                val result = withCompositionLocal(local provides name, content)
                events += "exit $name $result"
                return result
            }
        }

        compose {
            val result = syzygy(createGraph = { Graph("root") }) { root ->
                assertEquals(root.name, local.current)
                val childResult = syzygy(createGraph = { Graph("child") }) { child ->
                    assertEquals(child.name, local.current)
                    syzygy(createGraph = ::Any) {
                        assertEquals("child", local.current)
                        42
                    }
                }
                assertEquals("root", local.current)
                childResult + 1
            }
            assertEquals(43, result)
            assertNull(local.current)
        }
        assertEquals(listOf("enter root", "enter child", "exit child 42", "exit root 43"), events)
    }

    @Test
    fun failedFactoryDoesNotRunContent() {
        val failure = assertFailsWith<IllegalStateException> {
            compose {
                val factory: () -> Any = { error("factory failed") }
                syzygy(createGraph = factory) { error("content should not run") }
            }
        }
        assertEquals("factory failed", failure.message)
    }

    @Test
    fun abandonsAJustCreatedGraphWhenContentFails() {
        val events = mutableListOf<String>()
        val failure = assertFailsWith<IllegalStateException> {
            compose {
                syzygy(createGraph = { CloseableGraph("first", events) }) { error("content failed") }
            }
        }

        assertEquals("content failed", failure.message)
        assertEquals(listOf("close first"), events)
    }

    @Test
    fun synchronousCloseFailureIsReportedWithoutSkippingSiblingsOrParent() = checkCloseFailure(throwOnReport = false)

    @Test
    fun throwingReporterDoesNotInterruptPresenterCleanup() = checkCloseFailure(throwOnReport = true)

    private fun checkCloseFailure(throwOnReport: Boolean) {
        val events = mutableListOf<String>()
        val reportingFailure = IllegalStateException("reporter failed")
        val failures = mutableListOf<Throwable>()
        val failure = IllegalStateException("cleanup failed")
        compose(CoroutineExceptionHandler { _, error ->
            failures.add(error)
            if (throwOnReport) throw reportingFailure
        }) {
            val state = syzygy(createGraph = { AutoCloseable { events += "parent" } }) {
                val first = syzygy(createGraph = { AutoCloseable { events += "first" } }) { "first" }
                val second = syzygy(createGraph = {
                    AutoCloseable {
                        events += "second"
                        throw failure
                    }
                }) { "second" }
                first to second
            }
            assertEquals("first" to "second", state)
        }
        assertEquals(listOf("second", "first", "parent"), events)
        assertSame(failure, failures.single())
        if (throwOnReport) assertSame(reportingFailure, failure.suppressedExceptions.single())
    }

    private fun compose(context: CoroutineContext = EmptyCoroutineContext, content: @Composable () -> Unit) {
        val recomposer = Recomposer(context)
        val composition = Composition(NoOpApplier(), recomposer)
        try {
            composition.setContent(content)
        } finally {
            composition.dispose()
            recomposer.cancel()
        }
    }
}

private class CloseableGraph(
    private val name: String,
    private val events: MutableList<String>,
) : AutoCloseable, AlignmentStrategy {
    @Composable
    override fun <Result> align(
        retainGraph: () -> AutoCloseable,
        content: @Composable () -> Result,
    ): Result {
        DisposableEffect(Unit) {
            events.add("align $name")
            onDispose { events.add("leave $name") }
        }
        return content()
    }

    override fun close() {
        events.add("close $name")
    }
}

private class NoOpApplier : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun onClear() = Unit
}
