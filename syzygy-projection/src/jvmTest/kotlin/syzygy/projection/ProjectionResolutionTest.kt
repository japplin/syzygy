package syzygy.projection

import androidx.appstate.transform.testing.transformTest
import androidx.appstate.transform.transform
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlin.reflect.KClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import syzygy.syzygy

class ProjectionResolutionTest {
    private data class Row(val value: Int)
    private object Loading
    private object Outer

    private class Registry(
        override val projectionHost: ProjectionHost,
        projections: Map<KClass<*>, Projection<*>>,
        private val onClose: () -> Unit = {},
    ) : ProjectionRegistry, AutoCloseable {
        override val projections = projections.mapValues { lazyOf(it.value) }
        override fun close() = onClose()
    }

    private class Renderer<T : Any>(
        private val label: String,
        private val rendered: MutableList<String>,
    ) : Projection<T> {
        @Composable
        override fun project(output: T, modifier: Modifier) {
            SideEffect { rendered += label }
        }
    }

    @Test
    fun sameSingletonOnSeparateVisits() = checkVisits(Loading, gap = true)

    @Test
    fun sameSingletonAcrossImmediateReplacement() = checkVisits(Loading, gap = false)

    @Test
    fun equalNewOutputAfterChangingGraph() = checkVisits(Row(42), gap = false)

    @Test
    fun equalNewOutputAfterLeavingAndReentering() = checkVisits(Row(42), gap = true)

    @Test
    fun renderingStateAndEffectsBelongToTheProducingGraph() = transformTest {
        val host = ProjectionHost()
        val events = mutableListOf<String>()
        var visit by mutableStateOf("A")
        var number by mutableStateOf(1)
        val state = transform<Row?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            val graph = visit
            syzygy(graph, createGraph = {
                val projection = object : Projection<Row> {
                    @Composable
                    override fun project(output: Row, modifier: Modifier) {
                        val original = remember { graph }
                        DisposableEffect(Unit) {
                            events += "start $original"
                            onDispose { events += "dispose $original" }
                        }
                        SideEffect { events += "$graph uses $original for ${output.value}" }
                    }
                }
                Registry(host, mapOf(Row::class to projection)) { events += "close $graph" }
            }) { Row(number) }
        }
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            state.value?.let { host.Project(it) }
        }
        advance()
        number = 2
        advance()
        visit = "B"
        advance()
        assertEquals(
            listOf("start A", "A uses A for 1", "A uses A for 2", "dispose A", "close A", "start B", "B uses B for 2"),
            events,
        )
    }

    @Test
    fun equalSiblingRefreshKeepsTheEstablishedOwner() = transformTest {
        val host = ProjectionHost()
        val first = Row(42)
        val refreshed = first.copy()
        val other = first.copy()
        val rendered = mutableListOf<String>()
        var refresh by mutableStateOf(false)
        val state = transform<Pair<Row, Row>?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            val left = syzygy(createGraph = {
                Registry(host, mapOf(Row::class to Renderer<Row>("left", rendered)))
            }) { if (refresh) refreshed else first }
            val right = syzygy(createGraph = {
                Registry(host, mapOf(Row::class to Renderer<Row>("right", rendered)))
            }) { other }
            left to right
        }
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            state.value?.let { (left, right) ->
                host.Project(left)
                host.Project(right)
            }
        }
        advance()
        assertEquals(listOf("left", "right"), rendered)
        refresh = true
        advance()
        assertSame(first, state.value!!.first)
        assertSame(other, state.value!!.second)
        assertEquals(1, rendered.count { it == "right" })
    }

    @Test
    fun registrationKeepsTheLatestInstanceEvenWhenStateRetainsAnEqualValue() = transformTest {
        val host = ProjectionHost()
        val first = Row(42)
        val second = first.copy()
        val updates = mutableListOf<Row>()
        val registry = object : ProjectionRegistry {
            override val projectionHost = host
            override val projections: Map<KClass<*>, Lazy<Projection<*>>> =
                mapOf(Row::class to lazy { Renderer<Row>("row", mutableListOf()) })
            override val projectionTransitions = setOf(projectionTransition<Row> { _, new ->
                updates += new
                null
            })
        }
        var replace by mutableStateOf(false)
        val presentation = transform<Row?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            syzygy(createGraph = { registry }) { if (replace) second else first }
        }
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            presentation.value?.let { host.Project(it) }
        }

        advance()
        replace = true
        advance()
        assertSame(first, presentation.value)
        assertSame(second, updates.single())
    }

    private fun checkVisits(example: Any, gap: Boolean) = transformTest {
        val host = ProjectionHost()
        val closed = mutableListOf<String>()
        val rendered = mutableListOf<String>()
        var visit by mutableStateOf<String?>("one")
        val presentation = transform<Any?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            val id = visit
            if (id == null) null else syzygy(key = id, createGraph = {
                val projections = mapOf(example::class to Renderer<Any>(id, rendered))
                Registry(host, projections) { closed += id }
            }) {
                if (example is Row) example.copy() else example
            }
        }
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            presentation.value?.let { host.Project(it) }
        }

        advance()
        assertEquals("one", rendered.last())
        if (gap) {
            visit = null
            advance()
            assertEquals(listOf("one"), closed)
        }
        visit = "two"
        advance()
        assertEquals("rendered=$rendered closed=$closed", "two", rendered.last())
        assertEquals(listOf("one"), closed)
    }

    @Test
    fun plainNestedStateFollowsReplacementEvenWhenTheParentComparesEqual() = transformTest {
        data class Panel(val row: Row)
        val host = ProjectionHost()
        val rendered = mutableListOf<String>()
        val closed = mutableListOf<String>()
        val panel = object : Projection<Panel> {
            @Composable
            override fun project(output: Panel, modifier: Modifier) = Project(output.row)
        }
        var visit by mutableStateOf("first")
        val presentation = transform<Panel?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            syzygy(createGraph = { Registry(host, mapOf(Panel::class to panel)) }) {
                val id = visit
                Panel(syzygy(id, createGraph = {
                    Registry(host, mapOf(Row::class to Renderer<Row>(id, rendered))) { closed += id }
                }) {
                    Row(42)
                })
            }
        }
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            presentation.value?.let { host.Project(it) }
        }

        advance()
        val first = checkNotNull(presentation.value)
        assertEquals("first", rendered.last())
        visit = "second"
        advance()
        assertSame(first, presentation.value)
        assertEquals("second", rendered.last())
        assertEquals(listOf("first"), closed)
    }

    @Test
    fun parentRendererDisambiguatesSingletonsInSeparateBranches() = transformTest {
        data class Panel(val id: String, val content: Loading)
        val host = ProjectionHost()
        val rendered = mutableListOf<String>()
        val panel = object : Projection<Panel> {
            @Composable
            override fun project(output: Panel, modifier: Modifier) = Project(output.content)
        }
        val presentation = transform<List<Panel>>(emptyList(), scope = backgroundScope, dispatcher = testDispatcher) {
            listOf("left", "right").map { id ->
                syzygy(id, createGraph = { Registry(host, mapOf(Panel::class to panel)) }) {
                    val content = syzygy(createGraph = {
                        Registry(host, mapOf(Loading::class to Renderer<Loading>(id, rendered)))
                    }) {
                        Loading
                    }
                    Panel(id, content)
                }
            }
        }
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            for (output in presentation.value) host.Project(output)
        }
        advance()
        assertEquals(listOf("left", "right"), rendered)
    }

    @Test
    fun siblingSingletonsFailInPresentationBeforeRendering() {
        val failure = assertThrows(IllegalStateException::class.java) {
            transformTest {
                val host = ProjectionHost()
                val rendered = mutableListOf<String>()
                transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
                    for (id in listOf("left", "right")) {
                        syzygy(id, createGraph = {
                            Registry(host, mapOf(Loading::class to Renderer<Loading>(id, rendered)))
                        }) {
                            Loading
                        }
                    }
                }
                advance()
            }
        }
        assertTrue(failure.message.orEmpty().contains("Ambiguous projection ownership for Loading"))
        assertTrue(failure.message.orEmpty().contains("sibling Syzygies"))
    }

    @Test
    fun nestedSiblingsCannotStartSharingAnInstanceDuringRecomposition() {
        val failure = assertThrows(IllegalStateException::class.java) {
            transformTest {
                val host = ProjectionHost()
                val shared = Row(1)
                var share by mutableStateOf(false)
                val entries: Map<KClass<*>, Projection<*>> = mapOf(Row::class to Renderer<Row>("row", mutableListOf()))
                transform<Pair<Row, Row>?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
                    syzygy(createGraph = { Registry(host, entries) }) {
                        val left = syzygy(createGraph = { Registry(host, entries) }) { shared }
                        val right = syzygy(createGraph = { Registry(host, entries) }) {
                            if (share) shared else shared.copy()
                        }
                        left to right
                    }
                }
                advance()
                share = true
                advance()
            }
        }
        assertTrue(failure.message.orEmpty().contains("Ambiguous projection ownership for Row"))
    }

    @Test
    fun siblingsMaySwapInstancesAndReturnUnprojectedUnit() = transformTest {
        val host = ProjectionHost()
        val a = Row(1)
        val b = Row(2)
        val entries: Map<KClass<*>, Projection<*>> = mapOf(Row::class to Renderer<Row>("row", mutableListOf()))
        var swap by mutableStateOf(false)
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            syzygy(createGraph = { Registry(host, entries) }) { if (swap) b else a }
            syzygy(createGraph = { Registry(host, entries) }) { if (swap) a else b }
            repeat(2) { syzygy(it, createGraph = { Registry(host, entries) }) {} }
        }
        advance()
        swap = true
        advance()
    }

    @Test
    fun deferredRenderingInAnIndependentlyRecomposedSiblingIsRejected() {
        var presentations = 0
        val failure = assertThrows(IllegalStateException::class.java) {
            transformTest {
                val host = ProjectionHost()
                val registry = Registry(host, mapOf(Loading::class to Renderer<Loading>("row", mutableListOf())))
                val render = mutableStateOf(false)
                transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
                    val result = syzygy(createGraph = { registry }) {
                        presentations++
                        Loading
                    }
                    DeferredRenderer(host, render, result)
                }
                advance()
                render.value = true
                advance()
            }
        }
        assertEquals(1, presentations)
        assertTrue(failure.message.orEmpty().contains("separate UI composition"))
    }

    @Composable
    private fun DeferredRenderer(host: ProjectionHost, render: State<Boolean>, output: Loading) {
        if (render.value) host.Project(output)
    }

    @Test
    fun rendererCannotEnterAPresentationAlignment() {
        val failure = assertThrows(IllegalStateException::class.java) {
            transformTest {
                val host = ProjectionHost()
                val outer = object : Projection<Outer> {
                    @Composable
                    override fun project(output: Outer, modifier: Modifier) {
                        syzygy(createGraph = { Registry(host, emptyMap()) }) { Unit }
                    }
                }
                val presentation = transform<Outer?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
                    syzygy(createGraph = { Registry(host, mapOf(Outer::class to outer)) }) { Outer }
                }
                transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
                    presentation.value?.let { host.Project(it) }
                }
                advance()
            }
        }
        assertTrue(failure.message.orEmpty().contains("separate presentation composition"))
    }

    @Test
    fun presentationCannotRenderWithEitherProjectEntryPoint() {
        for (useHost in listOf(true, false)) {
            val failure = assertThrows(IllegalStateException::class.java) {
                transformTest {
                    val host = ProjectionHost()
                    val registry = Registry(host, mapOf(Row::class to Renderer<Row>("row", mutableListOf())))
                    transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
                        syzygy(createGraph = { registry }) {
                            if (useHost) host.Project(Row(42)) else Project(Row(42))
                        }
                    }
                    advance()
                }
            }
            assertTrue(failure.message.orEmpty().contains("separate UI composition"))
        }
    }

    @Test
    fun presentationCannotRenderItsOwnResultLaterInTheSamePass() {
        val failure = assertThrows(IllegalStateException::class.java) {
            transformTest {
                val host = ProjectionHost()
                val registry = Registry(host, mapOf(Row::class to Renderer<Row>("row", mutableListOf())))
                transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
                    val result = syzygy(createGraph = { registry }) { Row(42) }
                    host.Project(result)
                }
                advance()
            }
        }
        assertTrue(failure.message.orEmpty().contains("separate UI composition"))
    }

    @Test
    fun recompositionCannotRenderAnUnchangedPresentationResultInTheSamePass() {
        val failure = assertThrows(IllegalStateException::class.java) {
            transformTest {
                val host = ProjectionHost()
                val registry = Registry(host, mapOf(Loading::class to Renderer<Loading>("loading", mutableListOf())))
                var render by mutableStateOf(false)
                transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
                    val result = syzygy(createGraph = { registry }) { Loading }
                    if (render) host.Project(result)
                }
                advance()
                render = true
                advance()
            }
        }
        assertTrue(failure.message.orEmpty().contains("separate UI composition"))
    }

    @Test
    fun nestedRegistryWithAnUnrelatedHostFailsAtAlignment() {
        val failure = assertThrows(IllegalStateException::class.java) {
            transformTest {
                transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
                    syzygy(createGraph = { Registry(ProjectionHost(), emptyMap()) }) {
                        syzygy(createGraph = { Registry(ProjectionHost(), emptyMap()) }) {}
                    }
                }
                advance()
            }
        }
        assertTrue(failure.message.orEmpty().contains("share a ProjectionHost"))
    }

    @Test
    fun nearestTransitionWinsEvenIfBothRulesComeFromOneFactory() {
        val host = ProjectionHost()
        val retainGraph = { AutoCloseable {} }
        val names = mutableListOf<String>()
        fun rule(label: String) = projectionTransition<Row> { _, _ ->
            names += label
            null
        }
        val parent = ProjectionSnapshot(host, null, emptyMap(), setOf(rule("parent")), retainGraph)
        val child = ProjectionSnapshot(host, parent, emptyMap(), setOf(rule("child")), retainGraph)

        checkNotNull(child.findTransition(Row::class)).transform(Row(1), Row(2))
        assertEquals(listOf("child"), names)
    }

    @Test
    fun repeatedOverridesFromTheSameFactoryAreStillAmbiguous() {
        val host = ProjectionHost()
        val retainGraph = { AutoCloseable {} }
        fun rule(label: String) = projectionTransition<Row> { _, _ -> error(label) }
        val parent = ProjectionSnapshot(host, null, emptyMap(), setOf(rule("parent")), retainGraph)
        assertThrows(IllegalStateException::class.java) {
            ProjectionSnapshot(host, parent, emptyMap(), setOf(rule("one"), rule("two")), retainGraph)
        }
    }
}
