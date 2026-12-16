package syzygy.sample

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import syzygy.projection.Projection
import syzygy.projection.ProjectionHost
import syzygy.projection.ProjectionRegistry
import syzygy.projection.projectionTransition
import syzygy.syzygy

@OptIn(ExperimentalTestApi::class)
class GraphTransitionTest {
    private data class Page(val id: Int)

    @Test
    fun outgoingEffectSurvivesWhenBothGraphsHaveRules() = checkExit(firstHasRule = true)

    @Test
    fun outgoingEffectSurvivesWhenOnlyIncomingGraphHasRule() = checkExit(firstHasRule = false)

    private fun checkExit(firstHasRule: Boolean) = runComposeUiTest {
        val host = ProjectionHost()
        val current = mutableStateOf<Page?>(null)
        val events = mutableListOf<String>()
        fun graph(id: Int) = object : ProjectionRegistry, AutoCloseable {
            override val projectionHost = host
            override val projections: Map<KClass<*>, Lazy<Projection<*>>> = mapOf(
                Page::class to lazyOf(object : Projection<Page> {
                    @Composable
                    override fun project(output: Page, modifier: Modifier) {
                        DisposableEffect(Unit) {
                            events += "start $id"
                            onDispose { events += "stop $id" }
                        }
                        Text("Page " + output.id)
                    }
                }),
            )
            override val projectionTransitions = if (id == 1 && !firstHasRule) emptySet() else
                setOf(projectionTransition<Page> { _, _ -> fadeIn() togetherWith fadeOut() })

            override fun close() { events += "close $id" }
        }
        withPresentation { presenter ->
            fun present(id: Int) {
                presenter.setContent {
                    val page = syzygy(id, createGraph = { graph(id) }) { Page(id) }
                    SideEffect { current.value = page }
                }
            }
            present(1)
            setContent { host.Project(checkNotNull(current.value)) }
            waitForIdle()
            runOnIdle { present(2) }
            waitForIdle()
            runOnIdle {
                assertEquals(listOf("start 1", "start 2", "stop 1", "close 1"), events)
            }
        }
    }
}
