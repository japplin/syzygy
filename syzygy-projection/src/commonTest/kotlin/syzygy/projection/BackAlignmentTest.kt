package syzygy.projection

import androidx.appstate.transform.testing.transformTest
import androidx.appstate.transform.transform
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import syzygy.syzygy

class BackAlignmentTest {
    private class Page(val child: Page? = null)

    private class Graph(
        override val projectionHost: ProjectionHost,
        override val backStrategy: BackStrategy,
        showChild: () -> Boolean = { true },
    ) : ProjectionRegistry, BackAlignment {
        override val projections: Map<KClass<*>, Lazy<Projection<*>>> = mapOf(
            Page::class to lazyOf(object : Projection<Page> {
                @Composable
                override fun project(output: Page, modifier: Modifier) {
                    if (showChild()) output.child?.let { Project(it) }
                }
            }),
        )
    }

    private val host = ProjectionHost()
    private val events = mutableListOf<String>()

    private fun action(label: String): () -> Unit = { events += label }

    private inner class Window : NavigationEventDispatcherOwner {
        private val input = DirectNavigationEventInput()
        override val navigationEventDispatcher = NavigationEventDispatcher(
            onBackCompletedFallback = { events += "platform" },
        ).apply { addInput(input) }

        @Composable
        fun Render(page: Page, active: Boolean = true) {
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides this,
                LocalProjectionActive provides active,
            ) {
                host.Project(page)
            }
        }

        fun back() = input.backCompleted()
    }

    @Test
    fun strategiesUpdateWithoutChangingTheOutputAndFallBackOneLevelAtATime() = transformTest {
        val window = Window()
        val page = Page(Page())
        var child by mutableStateOf<String?>("detail")
        var parent by mutableStateOf(false)
        val state = transform<Page?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            syzygy(createGraph = { Graph(host, BackStrategy { if (parent) action("parent") else null }) }) {
                val detail = syzygy(createGraph = { Graph(host, BackStrategy { child?.let(::action) }) }) {
                    checkNotNull(page.child)
                }
                assertEquals(page.child, detail)
                page
            }
        }
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            state.value?.let { window.Render(it) }
        }
        advance()
        window.back()
        parent = true
        child = "updated"
        advance()
        window.back()
        child = null
        advance()
        window.back()
        parent = false
        advance()
        window.back()
        assertEquals(listOf("detail", "updated", "parent", "platform"), events)
    }

    @Test
    fun onlyEachWindowsActiveRenderingReceivesBack() = transformTest {
        val first = Window()
        val second = Window()
        var visible by mutableStateOf(false)
        var current by mutableStateOf(true)
        var mounted by mutableStateOf(true)
        val state = transform<Page?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            syzygy(createGraph = { Graph(host, BackStrategy { action("root") }) { visible } }) {
                Page(syzygy(createGraph = { Graph(host, BackStrategy { action("detail") }) }) { Page() })
            }
        }
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            state.value?.let {
                if (mounted) first.Render(it, current)
                second.Render(it)
            }
        }
        advance()
        first.back()
        visible = true
        advance()
        first.back()
        current = false
        advance()
        first.back()
        second.back()
        current = true
        advance()
        first.back()
        mounted = false
        advance()
        first.back()
        assertEquals(listOf("root", "detail", "platform", "detail", "detail", "platform"), events)
    }

    @Test
    fun forwardedChildCanDeferToAnAncestorWithoutItsOwnRendering() = transformTest {
        val window = Window()
        var enabled by mutableStateOf(true)
        val state = transform<Page?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            syzygy(createGraph = { Graph(host, BackStrategy { action("root") }) }) {
                syzygy(createGraph = { Graph(host, BackStrategy { if (enabled) action("child") else null }) }) {
                    Page()
                }
            }
        }
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            state.value?.let { window.Render(it) }
        }
        advance()
        window.back()
        enabled = false
        advance()
        window.back()
        assertEquals(listOf("child", "root"), events)
    }

    @Test
    fun renderingOnlyTheChildDoesNotActivateAnUnrenderedParent() = transformTest {
        val window = Window()
        val child = Page()
        val parent = Page(child)
        var forward by mutableStateOf(false)
        transform<Page?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            syzygy(createGraph = { Graph(host, BackStrategy { action("parent") }) }) {
                val result = syzygy(createGraph = { Graph(host, BackStrategy { null }) }) { child }
                if (forward) result else parent
            }
        }
        advance()
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) { window.Render(child) }
        advance()
        window.back()
        forward = true
        advance()
        window.back()
        forward = false
        advance()
        window.back()
        assertEquals(listOf("platform", "parent", "platform"), events)
    }

    @Test
    fun replacingASyzygyWithTheSameOutputSwitchesToTheNewStrategy() = transformTest {
        val window = Window()
        val page = Page()
        var visit by mutableStateOf("first")
        val presentation = transform<Page?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            val entry = visit
            syzygy(entry, createGraph = { Graph(host, BackStrategy { action(entry) }) }) { page }
        }
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            presentation.value?.let { window.Render(it) }
        }
        advance()
        window.back()
        visit = "second"
        advance()
        window.back()
        assertEquals(listOf("first", "second"), events)
    }

    @Test
    fun aHeldFrameCannotRunTheNextVisitsActionOrRetainARetiredStrategy() = transformTest {
        val window = Window()
        val first = Page()
        val second = Page()
        var presented by mutableStateOf<Page?>(first)
        var rendered by mutableStateOf(first)
        transform<Page?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            presented?.let { page ->
                syzygy(createGraph = {
                    Graph(host, BackStrategy { action(if (presented === first) "first" else "second") })
                }) { page }
            }
        }
        advance()
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) { window.Render(rendered) }
        advance()
        window.back()
        presented = second
        advance()
        window.back()
        rendered = second
        advance()
        window.back()
        presented = null
        advance()
        window.back()
        assertEquals(listOf("first", "platform", "second", "platform"), events)
    }
}
