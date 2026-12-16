package syzygy.sample

import androidx.activity.compose.setContent
import androidx.appstate.transform.transform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.reflect.KClass
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import syzygy.projection.BackHost
import syzygy.projection.BackOverlay
import syzygy.projection.Project
import syzygy.projection.Projection
import syzygy.projection.ProjectionHost
import syzygy.projection.ProjectionRegistry
import syzygy.projection.projectionTransition
import syzygy.syzygy

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ProjectionLifetimeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun closesTheOutgoingGraphAfterTheExitAnimation() = checkExit(sharedOutput = false)

    @Test
    fun outgoingAndIncomingGraphsCanRenderTheSameInstance() = checkExit(sharedOutput = true)

    @Test
    fun interruptedExitRetainsEachVisibleGraphAndRoutesBackToTheLatestVisit() =
        checkExit(sharedOutput = true, interrupt = true)

    private fun checkExit(sharedOutput: Boolean, interrupt: Boolean = false) {
        val host = ProjectionHost()
        val backHost = BackHost()
        val handledBack = mutableListOf<Int>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val closed = mutableListOf<Int>()
        val shared = ScreenOutput(0)
        var route by mutableIntStateOf(0)
        try {
            compose.activityRule.scenario.onActivity { activity ->
                val presentation = transform<AppOutput?>(
                    initialValue = null,
                    scope = scope,
                    dispatcher = Dispatchers.Main.immediate,
                ) {
                    syzygy(createGraph = { AppGraph(host) }) {
                        val index = route
                        val screen = syzygy(index, createGraph = {
                            ScreenGraph(host, index, closed) { handledBack += index }
                        }) {
                            if (sharedOutput) shared else ScreenOutput(index)
                        }
                        AppOutput(index, screen)
                    }
                }
                activity.setContent {
                    backHost.Content {
                        val state by presentation
                        state?.let { host.Project(it, Marker) }
                    }
                }
            }

            compose.onNodeWithText("Route 0").assertExists()
            compose.mainClock.autoAdvance = false
            compose.runOnUiThread {
                backHost.dispatchBack()
                route = 1
            }
            compose.waitUntil(5_000) {
                compose.mainClock.advanceTimeByFrame()
                compose.onAllNodesWithText("Route 1").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Route 0").assertExists()
            compose.runOnUiThread {
                backHost.dispatchBack()
                assertEquals(listOf(0, 1), handledBack)
                assertEquals(emptyList<Int>(), closed)
            }

            if (interrupt) {
                compose.mainClock.advanceTimeBy(150)
                compose.runOnUiThread { route = 2 }
                compose.waitUntil(5_000) {
                    compose.mainClock.advanceTimeByFrame()
                    compose.onAllNodesWithText("Route 2").fetchSemanticsNodes().isNotEmpty()
                }
                compose.runOnUiThread {
                    backHost.dispatchBack()
                    assertEquals(listOf(0, 1, 2), handledBack)
                }
            }

            val expected = if (interrupt) listOf(0, 1) else listOf(0)
            compose.mainClock.autoAdvance = true
            compose.waitUntil(5_000) {
                compose.runOnUiThread { closed.sorted() == expected }
            }
            compose.onNodeWithText("Route 0").assertDoesNotExist()
            if (interrupt) compose.onNodeWithText("Route 1").assertDoesNotExist()
            compose.onNodeWithText(if (interrupt) "Route 2" else "Route 1").assertExists()
        } finally {
            compose.mainClock.autoAdvance = true
            scope.cancel()
        }
    }

    private data class AppOutput(val route: Int, val screen: ScreenOutput)
    private data class ScreenOutput(val index: Int)
    private object Marker : Modifier.Element

    private class AppGraph(override val projectionHost: ProjectionHost) : ProjectionRegistry {
        override val projections: Map<KClass<*>, Lazy<Projection<*>>> = mapOf(
            AppOutput::class to lazy {
                object : Projection<AppOutput> {
                    @Composable
                    override fun project(output: AppOutput, modifier: Modifier) {
                        Project(output.screen, modifier)
                    }
                }
            },
        )
        override val projectionTransitions = setOf(projectionTransition<AppOutput> { old, new ->
            if (old.route != new.route) fadeIn(tween(1_000)) togetherWith fadeOut(tween(1_000)) else null
        })
    }

    private class ScreenGraph(
        override val projectionHost: ProjectionHost,
        private val index: Int,
        private val closed: MutableList<Int>,
        private val onBack: () -> Unit,
    ) : ProjectionRegistry, AutoCloseable {
        override val projections: Map<KClass<*>, Lazy<Projection<*>>> = mapOf(
            ScreenOutput::class to lazy {
                object : Projection<ScreenOutput> {
                    @Composable
                    override fun project(output: ScreenOutput, modifier: Modifier) {
                        check(modifier === Marker) { "Modifier was lost during the transition." }
                        check(index !in closed) { "Tried to render a closed graph." }
                        // The outgoing overlay would win on draw order alone.
                        BackOverlay(order = -index, onBackPress = onBack) {
                            Text("Route $index")
                        }
                    }
                }
            },
        )

        override fun close() {
            closed += index
        }
    }
}
