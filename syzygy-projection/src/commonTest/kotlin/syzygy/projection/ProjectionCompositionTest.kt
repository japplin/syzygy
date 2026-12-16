package syzygy.projection

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.Modifier
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlinx.coroutines.CoroutineExceptionHandler
import syzygy.syzygy

class ProjectionCompositionTest {
    @Test
    fun abandonedPresentationDoesNotBlockRetryWithTheSameOutput() {
        val host = ProjectionHost()
        val row = Row()
        var closed = 0
        fun present(fail: Boolean) = withComposition { presentation ->
            val graph = RowGraph(host, lazy { error("unused") }) { closed++ }
            presentation.setContent {
                val output = syzygy(createGraph = { graph }) { row }
                assertSame(row, output)
                if (fail) error("failed composition")
            }
        }
        val failure = assertFailsWith<IllegalStateException> { present(fail = true) }
        assertEquals("failed composition", failure.message)
        assertEquals(1, closed)
        val missing = assertFailsWith<IllegalStateException> {
            withComposition { ui -> ui.setContent { host.Project(row) } }
        }
        assertEquals("No graph registered Row with this ProjectionHost.", missing.message)
        present(fail = false)
        assertEquals(2, closed)
    }

    @Test
    fun failedLazyInitializationReleasesTheRenderingHold() {
        val host = ProjectionHost()
        val row = Row()
        var closed = 0
        withComposition { presentation ->
            val graph = RowGraph(host, lazy { error("failed initialization") }) { closed++ }
            presentation.setContent {
                val output = syzygy(createGraph = { graph }) { row }
                assertSame(row, output)
            }
            val failure = assertFailsWith<IllegalStateException> {
                withComposition { ui -> ui.setContent { host.Project(row) } }
            }
            assertEquals("failed initialization", failure.message)
            assertEquals(0, closed)
        }
        assertEquals(1, closed)
    }

    @Test
    fun lastRenderingReportsCloseFailureAndReleasesOtherGraphs() = checkCloseFailure(throwOnReport = false)

    @Test
    fun throwingReporterDoesNotInterruptRenderingCleanup() = checkCloseFailure(throwOnReport = true)

    private fun checkCloseFailure(throwOnReport: Boolean) {
        val host = ProjectionHost()
        val events = mutableListOf<String>()
        val reportingFailure = IllegalStateException("reporter failed")
        val failures = mutableListOf<Throwable>()
        val failure = IllegalStateException("close failed")
        val projection = lazyOf(object : Projection<Row> {
            @Composable
            override fun project(output: Row, modifier: Modifier) = Unit
        })
        val first = Row()
        val second = Row()
        withComposition(CoroutineExceptionHandler { _, error ->
            failures.add(error)
            if (throwOnReport) throw reportingFailure
        }) { ui ->
            withComposition { presentation ->
                presentation.setContent {
                    val left = syzygy(createGraph = {
                        RowGraph(host, projection) { events += "first" }
                    }) { first }
                    val right = syzygy(createGraph = {
                        RowGraph(host, projection) {
                            events += "second"
                            throw failure
                        }
                    }) { second }
                    assertSame(first, left)
                    assertSame(second, right)
                }
                ui.setContent {
                    host.Project(first)
                    host.Project(second)
                }
            }
            assertEquals(emptyList(), events)
        }
        assertEquals(listOf("second", "first"), events)
        assertSame(failure, failures.single())
        if (throwOnReport) assertSame(reportingFailure, failure.suppressedExceptions.single())
    }

    internal class Row

    internal class RowGraph(
        override val projectionHost: ProjectionHost,
        projection: Lazy<Projection<Row>>,
        private val onClose: () -> Unit,
    ) : ProjectionRegistry, AutoCloseable {
        override val projections: Map<KClass<*>, Lazy<Projection<*>>> = mapOf(Row::class to projection)
        override fun close() = onClose()
    }
}

internal fun withComposition(context: CoroutineContext = EmptyCoroutineContext, block: (Composition) -> Unit) {
    val recomposer = Recomposer(context)
    val composition = Composition(object : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun onClear() = Unit
    }, recomposer)
    try {
        block(composition)
    } finally {
        try {
            composition.dispose()
        } finally {
            recomposer.cancel()
        }
    }
}
