package syzygy.projection

import androidx.appstate.transform.testing.transformTest
import androidx.appstate.transform.transform
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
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

    @kotlin.jvm.JvmInline
    private value class Id(val value: Int)
    private data class IdPanel(val child: Id)

    @Test
    fun nestedValueClassKeepsItsChildRenderer() {
        val host = ProjectionHost()
        val rendered = mutableListOf<Id>()
        val panelProjection = object : Projection<IdPanel> {
            @Composable
            override fun project(output: IdPanel, modifier: Modifier) = Project(output.child)
        }
        val idProjection = object : Projection<Id> {
            @Composable
            override fun project(output: Id, modifier: Modifier) {
                SideEffect { rendered += output }
            }
        }
        withComposition { presenter ->
            lateinit var panel: IdPanel
            presenter.setContent {
                panel = syzygy(createGraph = {
                    Registry(host, mapOf(IdPanel::class to panelProjection))
                }) {
                    val child = syzygy(createGraph = {
                        Registry(host, mapOf(Id::class to idProjection))
                    }) { Id(8888) }
                    IdPanel(child)
                }
            }
            withComposition { ui -> ui.setContent { host.Project(panel) } }
            assertEquals(listOf(panel.child), rendered)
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
    fun heldValueStaysWithItsProducerWhenOnlyASiblingStillMatches() = transformTest {
        val host = ProjectionHost()
        var value by mutableStateOf(1)
        val rendered = mutableListOf<String>()
        val state = transform<Row?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            val left = syzygy(createGraph = {
                Registry(host, mapOf(Row::class to Renderer<Row>("left", rendered)))
            }) { Row(value) }
            val right = syzygy(createGraph = {
                Registry(host, mapOf(Row::class to Renderer<Row>("right", rendered)))
            }) { Row(1) }
            check(left !== right)
            left
        }
        advance()
        val held = checkNotNull(state.value)
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) { host.Project(held) }
        advance()
        value = 2
        advance()
        assertEquals(2, state.value?.value)
        assertEquals(listOf("left"), rendered)
    }

    @Test
    fun nestedValueReturningToParentReleasesPreviousChild() = transformTest {
        data class Panel(val child: Boolean, val row: Row)
        val host = ProjectionHost()
        val events = mutableListOf<String>()
        val row = Row(0)
        var child by mutableStateOf(true)
        val panel = object : Projection<Panel> {
            @Composable
            override fun project(output: Panel, modifier: Modifier) = Project(output.row)
        }
        val state = transform<Panel?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            syzygy(createGraph = {
                Registry(host, mapOf(Panel::class to panel, Row::class to Renderer<Row>("parent", events)))
            }) {
                val nested = if (child) {
                    syzygy(createGraph = {
                        Registry(host, mapOf(Row::class to Renderer<Row>("child", events))) { events += "close child" }
                    }) { row }
                } else row
                Panel(child, nested)
            }
        }
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            state.value?.let { host.Project(it) }
        }
        advance()
        assertEquals(listOf("child"), events)
        child = false
        advance()
        assertEquals(listOf("child", "close child", "parent"), events)
        child = true
        advance()
        assertEquals("child", events.last())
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
        assertEquals("two", rendered.last(), "rendered=$rendered closed=$closed")
        assertEquals(listOf("one"), closed)
    }

    @Test
    fun plainNestedStateFollowsReplacementEvenWhenTheParentComparesEqual() =
        checkNestedReplacement(initiallyVisible = true)

    @Test
    fun hiddenChildFirstRendersAfterEqualReplacement() = checkNestedReplacement(initiallyVisible = false)

    private fun checkNestedReplacement(initiallyVisible: Boolean) = transformTest {
        var visible by mutableStateOf(initiallyVisible)
        data class Panel(val row: Row)
        val host = ProjectionHost()
        val rendered = mutableListOf<String>()
        val closed = mutableListOf<String>()
        val panel = object : Projection<Panel> {
            @Composable
            override fun project(output: Panel, modifier: Modifier) {
                if (visible) Project(output.row)
            }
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
        if (initiallyVisible) assertEquals("first", rendered.last()) else assertTrue(rendered.isEmpty())
        visit = "second"
        advance()
        assertSame(first, presentation.value)
        visible = true
        advance()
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
    fun siblingSingletonsFailInPresentationBeforeRendering() = transformTest {
        val failure = assertTransformFails {
            val host = ProjectionHost()
            val rendered = mutableListOf<String>()
            transform(Unit, scope = this, dispatcher = testDispatcher) {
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
        assertTrue(failure.message.orEmpty().contains("Ambiguous projection ownership for Loading"))
        assertTrue(failure.message.orEmpty().contains("sibling Syzygies"))
    }

    @Test
    fun nestedSiblingsCannotStartSharingAnInstanceDuringRecomposition() = transformTest {
        val failure = assertTransformFails {
            val host = ProjectionHost()
            val shared = Row(1)
            var share by mutableStateOf(false)
            val entries: Map<KClass<*>, Projection<*>> = mapOf(Row::class to Renderer<Row>("row", mutableListOf()))
            transform<Pair<Row, Row>?>(null, scope = this, dispatcher = testDispatcher) {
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
        assertTrue(failure.message.orEmpty().contains("Ambiguous projection ownership for Row"))
    }

    @Test
    fun siblingsMaySwapInstancesAndShareAnUnprojectedSingleton() = transformTest {
        val host = ProjectionHost()
        val a = Row(1)
        val b = Row(2)
        val entries: Map<KClass<*>, Projection<*>> = mapOf(Row::class to Renderer<Row>("row", mutableListOf()))
        var swap by mutableStateOf(false)
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            syzygy(createGraph = { Registry(host, entries) }) { if (swap) b else a }
            syzygy(createGraph = { Registry(host, entries) }) { if (swap) a else b }
            repeat(2) { index ->
                val output = syzygy(index, createGraph = { Registry(host, entries) }) { Loading }
                assertSame(Loading, output)
            }
        }
        advance()
        swap = true
        advance()
    }

    @Test
    fun deferredRenderingInAnIndependentlyRecomposedSiblingIsRejected() = transformTest {
        var presentations = 0
        val failure = assertTransformFails {
            val host = ProjectionHost()
            val registry = Registry(host, mapOf(Loading::class to Renderer<Loading>("row", mutableListOf())))
            val render = mutableStateOf(false)
            transform(Unit, scope = this, dispatcher = testDispatcher) {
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
        assertEquals(1, presentations)
        assertTrue(failure.message.orEmpty().contains("separate UI composition"))
    }

    @Composable
    private fun DeferredRenderer(host: ProjectionHost, render: State<Boolean>, output: Loading) {
        if (render.value) host.Project(output)
    }

    @Test
    fun rendererCannotEnterAPresentationAlignment() = transformTest {
        val failure = assertTransformFails {
            val host = ProjectionHost()
            val outer = object : Projection<Outer> {
                @Composable
                override fun project(output: Outer, modifier: Modifier) {
                    syzygy(createGraph = { Registry(host, emptyMap()) }) { Loading }
                }
            }
            val presentation = transform<Outer?>(null, scope = this, dispatcher = testDispatcher) {
                syzygy(createGraph = { Registry(host, mapOf(Outer::class to outer)) }) { Outer }
            }
            transform(Unit, scope = this, dispatcher = testDispatcher) {
                presentation.value?.let { host.Project(it) }
            }
            advance()
        }
        assertTrue(failure.message.orEmpty().contains("separate presentation composition"))
    }

    @Test
    fun presentationCannotRenderWithEitherProjectEntryPoint() = transformTest {
        for (useHost in listOf(true, false)) {
            val failure = assertTransformFails {
                val host = ProjectionHost()
                val registry = Registry(host, mapOf(Row::class to Renderer<Row>("row", mutableListOf())))
                transform<Row?>(null, scope = this, dispatcher = testDispatcher) {
                    syzygy(createGraph = { registry }) {
                        val row = Row(42)
                        if (useHost) host.Project(row) else Project(row)
                        row
                    }
                }
                advance()
            }
            assertTrue(failure.message.orEmpty().contains("separate UI composition"))
        }
    }

    @Test
    fun presentationCannotRenderLaterInTheSamePass() = transformTest {
        for (projected in listOf(true, false)) {
            val failure = assertTransformFails {
                val host = ProjectionHost()
                val registry = if (projected) {
                    Registry(host, mapOf(Row::class to Renderer<Row>("row", mutableListOf())))
                } else Registry(host, emptyMap())
                transform(Unit, scope = this, dispatcher = testDispatcher) {
                    val result = syzygy(createGraph = { registry }) { Row(42) }
                    // A derived read can advance the snapshot ID within the same composition.
                    host.Project(derivedStateOf { result }.value)
                }
                advance()
            }
            assertTrue(failure.message.orEmpty().contains("separate UI composition"))
        }
    }

    @Test
    fun recompositionCannotRenderAnUnchangedPresentationResultInTheSamePass() = transformTest {
        val failure = assertTransformFails {
            val host = ProjectionHost()
            val registry = Registry(host, mapOf(Loading::class to Renderer<Loading>("loading", mutableListOf())))
            var render by mutableStateOf(false)
            transform(Unit, scope = this, dispatcher = testDispatcher) {
                val result = syzygy(createGraph = { registry }) { Loading }
                if (render) host.Project(result)
            }
            advance()
            render = true
            advance()
        }
        assertTrue(failure.message.orEmpty().contains("separate UI composition"))
    }

    @Test
    fun nestedRegistryWithAnUnrelatedHostFailsAtAlignment() = transformTest {
        val failure = assertTransformFails {
            transform<Loading?>(null, scope = this, dispatcher = testDispatcher) {
                syzygy(createGraph = { Registry(ProjectionHost(), emptyMap()) }) {
                    syzygy(createGraph = { Registry(ProjectionHost(), emptyMap()) }) { Loading }
                }
            }
            advance()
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
        assertFailsWith<IllegalStateException> {
            ProjectionSnapshot(host, parent, emptyMap(), setOf(rule("one"), rule("two")), retainGraph)
        }
    }
}
