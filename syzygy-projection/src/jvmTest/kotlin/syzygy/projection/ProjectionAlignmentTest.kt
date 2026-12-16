package syzygy.projection

import androidx.appstate.transform.testing.transformTest
import androidx.appstate.transform.transform
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlin.reflect.KClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import syzygy.syzygy

class ProjectionAlignmentTest {
    @Test
    fun onlyRenderingInitializesEntriesAndModifierChangesDoNotRecreateThem() = transformTest {
        val host = ProjectionHost()
        val rendered = mutableListOf<Modifier>()
        var creations = 0
        val registry = object : ProjectionRegistry {
            override val projectionHost = host
            override val projections: Map<KClass<*>, Lazy<Projection<*>>> = mapOf(
                Screen::class to lazy {
                    creations++
                    object : Projection<Screen> {
                        @Composable
                        override fun project(output: Screen, modifier: Modifier) {
                            Project(output.row, modifier)
                        }
                    }
                },
                Row::class to lazy {
                    creations++
                    object : Projection<Row> {
                        @Composable
                        override fun project(output: Row, modifier: Modifier) {
                            SideEffect { rendered += modifier }
                        }
                    }
                },
                AppOutput::class to lazy { error("Unused projection was initialized") },
            )
        }
        val presentation = transform<Screen?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            syzygy(createGraph = { registry }) { Screen(Row("name")) }
        }
        advance()
        assertEquals(0, creations)

        val marker = object : Modifier.Element {}
        var modifier by mutableStateOf<Modifier>(Modifier)
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            presentation.value?.let { host.Project(it, modifier) }
        }
        advance()
        modifier = marker
        advance()
        assertEquals(listOf(Modifier, marker), rendered)
        assertEquals(2, creations)
    }

    @Test
    fun siblingGraphsRenderTheSameTypeUsingTheirOwnCompleteRegistries() = transformTest {
        val host = ProjectionHost()
        val rendered = mutableListOf<String>()
        val rowProjection = Row::class to RowProjection(rendered)
        data class Split(val left: Screen, val right: Screen)
        val split = object : Projection<Split> {
            @Composable
            override fun project(output: Split, modifier: Modifier) {
                Project(output.left)
                Project(output.right)
            }
        }
        val presentation = transform<Split?>(
            initialValue = null,
            scope = backgroundScope,
            dispatcher = testDispatcher,
        ) {
            syzygy(createGraph = { Graph(host, Split::class to split) }) {
                val left = syzygy(createGraph = {
                    Graph(host, rowProjection, Screen::class to ScreenProjection("left", rendered))
                }) {
                    Screen(Row("shared"))
                }
                val right = syzygy(createGraph = {
                    Graph(host, rowProjection, Screen::class to ScreenProjection("right", rendered))
                }) {
                    Screen(Row("shared"))
                }
                Split(left, right)
            }
        }
        transform(initialValue = Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            presentation.value?.let { host.Project(it) }
        }

        advance()
        assertEquals(listOf("left", "row shared", "right", "row shared"), rendered)
    }

    @Test
    fun anOutgoingRenderingKeepsItsGraphOpenUntilTheRenderingLeavesComposition() = transformTest {
        val host = ProjectionHost()
        val rendered = mutableListOf<String>()
        val closed = mutableListOf<Int>()
        val appProjection = AppOutput::class to object : Projection<AppOutput> {
            @Composable
            override fun project(output: AppOutput, modifier: Modifier) {
                SideEffect { rendered += "app" }
                Project(output.screen)
            }
        }
        var route by mutableStateOf(0)
        var showOutgoing by mutableStateOf(true)
        var showIncoming by mutableStateOf(false)
        val state = transform<AppOutput?>(
            initialValue = null,
            scope = backgroundScope,
            dispatcher = testDispatcher,
        ) {
            syzygy(createGraph = { Graph(host, appProjection) }) {
                val index = route
                val screenProjection = Screen::class to ScreenProjection("route $index", rendered)
                val screen = syzygy(key = index, createGraph = {
                    Graph(host, appProjection, screenProjection) { closed += index }
                }) {
                    val row = syzygy(createGraph = {
                        Graph(host, appProjection, screenProjection, Row::class to RowProjection(rendered))
                    }) {
                        Row("from $index")
                    }
                    Screen(row)
                }
                AppOutput(screen)
            }
        }

        advance()
        val outgoing = checkNotNull(state.value)

        transform(initialValue = Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            if (showOutgoing) host.Project(outgoing)
            if (showIncoming) host.Project(checkNotNull(state.value))
        }

        advance()
        route = 1
        showIncoming = true
        advance()
        assertEquals(emptyList<Int>(), closed)
        assertTrue("route 0" in rendered)
        assertTrue("row from 0" in rendered)
        assertTrue("route 1" in rendered)
        assertTrue("row from 1" in rendered)

        showOutgoing = false
        advance()
        assertEquals(listOf(0), closed)
    }

    @Test
    fun hostDistinguishesEqualOutputsAndKeepsTheProducingAlignment() = transformTest {
        val host = ProjectionHost()
        val rendered = mutableListOf<String>()
        val rowProjection = Row::class to RowProjection(rendered)
        val presentation = transform<Pair<Screen, Screen>?>(
            initialValue = null,
            scope = backgroundScope,
            dispatcher = testDispatcher,
        ) {
            syzygy(createGraph = { Graph(host) }) {
                val left = syzygy(createGraph = {
                    Graph(
                        host,
                        Screen::class to ScreenProjection("outer", rendered),
                        rowProjection,
                    )
                }) {
                    syzygy(createGraph = {
                        Graph(host, rowProjection, Screen::class to ScreenProjection("left", rendered))
                    }) {
                        Screen(Row("shared"))
                    }
                }
                val right = syzygy(createGraph = {
                    Graph(
                        host,
                        Screen::class to ScreenProjection("right", rendered),
                        rowProjection,
                    )
                }) {
                    Screen(Row("shared"))
                }
                left to right
            }
        }

        advance()
        val (left, right) = checkNotNull(presentation.value)
        assertEquals(left, right)
        assertNotSame(left, right)
        transform(initialValue = Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            host.Project(left)
            host.Project(right)
        }

        advance()
        assertEquals(listOf("left", "row shared", "right", "row shared"), rendered)
    }

    @Test
    fun registryIsCapturedOnceAcrossPresenterAndRendererRecompositions() = transformTest {
        val host = ProjectionHost()
        val rendered = mutableListOf<String>()
        var registrations = 0
        val rowProjection = RowProjection(rendered)
        val registry = object : ProjectionRegistry {
            override val projectionHost = host
            override val projections: Map<KClass<*>, Lazy<Projection<*>>>
                get() {
                    registrations++
                    return mapOf(Row::class to lazyOf(rowProjection))
                }
        }
        var name by mutableStateOf("first")
        val presentation = transform<Row?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            syzygy(createGraph = { registry }) { Row(name) }
        }
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            presentation.value?.let { host.Project(it) }
        }

        advance()
        name = "second"
        advance()

        assertEquals(listOf("row first", "row second"), rendered)
        assertEquals(1, registrations)
    }

    @Test
    fun nestedOutputRequiresAMatchingProjectionInTheRenderingGraph() {
        val failure = assertThrows(IllegalStateException::class.java) {
            transformTest {
                val host = ProjectionHost()
                val state = transform<Screen?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
                    syzygy(createGraph = {
                        Graph(host, Screen::class to ScreenProjection("screen", mutableListOf()))
                    }) {
                        Screen(Row("missing row projection"))
                    }
                }
                transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
                    state.value?.let { host.Project(it) }
                }
                advance()
            }
        }
        assertTrue(failure.message.orEmpty().contains("no projection for Row"))
    }

    @Test
    fun rootOutputRequiresTheHostThatRegisteredIt() {
        val failure = assertThrows(IllegalStateException::class.java) {
            transformTest {
                transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
                    Project(Row("no host"))
                }
                advance()
            }
        }
        assertTrue(failure.message.orEmpty().contains("ProjectionHost"))
    }
}

private data class AppOutput(val screen: Screen)

private data class Screen(val row: Row)

private data class Row(val name: String)

private class ScreenProjection(
    private val label: String,
    private val rendered: MutableList<String>,
) : Projection<Screen> {
    @Composable
    override fun project(output: Screen, modifier: Modifier) {
        SideEffect { rendered += label }
        Project(output.row)
    }
}

private class RowProjection(private val rendered: MutableList<String>) : Projection<Row> {
    @Composable
    override fun project(output: Row, modifier: Modifier) {
        SideEffect { rendered += "row ${output.name}" }
    }
}

private class Graph(
    override val projectionHost: ProjectionHost,
    vararg projections: Pair<KClass<*>, Projection<*>>,
    private val onClose: () -> Unit = {},
) : ProjectionRegistry, AutoCloseable {
    override val projections = projections.toMap().mapValues { lazyOf(it.value) }

    override fun close() = onClose()
}
