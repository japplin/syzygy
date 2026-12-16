package syzygy.sample

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import syzygy.projection.Project
import syzygy.projection.Projection
import syzygy.projection.ProjectionHost
import syzygy.projection.ProjectionRegistry
import syzygy.projection.projectionTransition
import syzygy.syzygy

@OptIn(ExperimentalTestApi::class)
class ProjectionExitTest {
    private object Root
    private object Loading
    private data class Page(val id: Int)

    @Test
    fun firstExitKeepsExistingPageWhenStartingOnPage() = checkExit(false)

    @Test
    fun firstExitKeepsExistingPageAfterLoading() = checkExit(true)

    private fun checkExit(startLoading: Boolean) = runComposeUiTest {
        val host = ProjectionHost()
        val events = mutableListOf<String>()
        var currentPage by mutableStateOf<Any>(if (startLoading) Loading else Page(1))
        val registry = object : ProjectionRegistry {
            override val projectionHost = host
            override val projections: Map<KClass<*>, Lazy<Projection<*>>> = mapOf(
                Root::class to lazyOf(object : Projection<Root> {
                    @Composable override fun project(output: Root, modifier: Modifier) {
                        Project(currentPage)
                    }
                }),
                Loading::class to lazyOf(object : Projection<Loading> {
                    @Composable override fun project(output: Loading, modifier: Modifier) = Text("Loading")
                }),
                Page::class to lazyOf(object : Projection<Page> {
                    @Composable override fun project(output: Page, modifier: Modifier) {
                        DisposableEffect(Unit) {
                            events += "start " + output.id
                            onDispose { events += "stop " + output.id }
                        }
                        Text("Page " + output.id)
                    }
                }),
            )
            override val projectionTransitions = setOf(projectionTransition<Page> { _, _ ->
                fadeIn() togetherWith fadeOut()
            })
        }
        withPresentation { presenter ->
            presenter.setContent {
                val root = syzygy(createGraph = { registry }) { Root }
                assertEquals(Root, root)
            }
            setContent { host.Project(Root) }
            waitForIdle()
            if (startLoading) runOnIdle { currentPage = Page(1) }
            waitForIdle()
            runOnIdle {
                assertEquals(listOf("start 1"), events)
                currentPage = Page(2)
            }
            waitForIdle()
            runOnIdle {
                assertEquals(1, events.count { it == "start 1" }, events.toString())
                assertEquals(1, events.count { it == "start 2" }, events.toString())
                assertEquals(1, events.count { it == "stop 1" }, events.toString())
            }
        }
    }
}
