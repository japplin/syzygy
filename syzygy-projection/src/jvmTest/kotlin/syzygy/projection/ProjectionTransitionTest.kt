package syzygy.projection

import androidx.appstate.transform.testing.transformTest
import androidx.appstate.transform.transform
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlin.reflect.KClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import syzygy.syzygy

class ProjectionTransitionTest {
    @Test
    fun eachProjectComparesItsOwnValuesAndKeepsItsRenderingWhenTheRuleReturnsNull() = transformTest {
        val comparisons = mutableListOf<Pair<String, String>>()
        val renderings = mutableMapOf<String, Any>()
        val host = ProjectionHost()
        data class Columns(val left: Output, val right: Output)
        val graph = object : ProjectionRegistry {
            override val projectionHost = host
            override val projections: Map<KClass<*>, Lazy<Projection<*>>> = mapOf(
                Columns::class to lazy {
                    object : Projection<Columns> {
                        @Composable
                        override fun project(output: Columns, modifier: Modifier) {
                            Project(output.left)
                            Project(output.right)
                        }
                    }
                },
                Output::class to lazy {
                    object : Projection<Output> {
                        @Composable
                        override fun project(output: Output, modifier: Modifier) {
                            val rendering = remember { Any() }
                            SideEffect { renderings[output.name] = rendering }
                        }
                    }
                },
            )
            override val projectionTransitions = setOf(projectionTransition<Output> { old, new ->
                comparisons += old.name to new.name
                null
            })
        }
        var left by mutableStateOf(Output("left first"))
        var right by mutableStateOf(Output("right first"))
        val presentation = transform<Columns?>(
            initialValue = null,
            scope = backgroundScope,
            dispatcher = testDispatcher,
        ) {
            syzygy(createGraph = { graph }) { Columns(left, right) }
        }
        transform(initialValue = Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            presentation.value?.let { host.Project(it) }
        }

        advance()
        assertEquals(emptyList<Pair<String, String>>(), comparisons)
        val leftRendering = renderings.getValue("left first")
        val rightRendering = renderings.getValue("right first")
        assertNotSame(leftRendering, rightRendering)

        left = Output("left second")
        advance()
        right = Output("right second")
        advance()
        left = Output("left third")
        advance()

        assertEquals(
            listOf("left first" to "left second", "right first" to "right second", "left second" to "left third"),
            comparisons,
        )
        assertSame(leftRendering, renderings.getValue("left third"))
        assertSame(rightRendering, renderings.getValue("right second"))
    }

    @Test
    fun nearestRuleWinsWhenMetroIncludesInheritedContributionsInTheSet() {
        val app = appRule()
        val feature = featureRule()
        val host = ProjectionHost()
        val retainGraph = { AutoCloseable {} }
        val root = ProjectionSnapshot(host, null, emptyMap(), setOf(app), retainGraph)
        val child = ProjectionSnapshot(host, root, emptyMap(), setOf(appRule(), feature), retainGraph)
        val grandchild = ProjectionSnapshot(host, child, emptyMap(), setOf(appRule(), featureRule()), retainGraph)
        val sibling = ProjectionSnapshot(host, root, emptyMap(), setOf(appRule()), retainGraph)

        assertSame(feature, child.findTransition(Output::class))
        assertSame(feature, grandchild.findTransition(Output::class))
        assertSame(app, sibling.findTransition(Output::class))
    }

    private fun appRule() = projectionTransition<Output> { _, _ -> null }

    private fun featureRule() = projectionTransition<Output> { _, _ -> null }

    private data class Output(val name: String)
}
