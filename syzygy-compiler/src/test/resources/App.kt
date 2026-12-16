package consumer

import androidx.appstate.transform.testing.transformTest
import androidx.appstate.transform.transform
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import dev.zacsweers.metro.*
import example.*
import syzygy.projection.*
import syzygy.syzygy

data class Panel(val content: Search)
internal data object Unused
var constructions = 0
val tag = object : Modifier.Element {}

@ContributesProjection(AppScope::class)
@Composable
fun PanelUi(state: Panel) {
    Project(state.content, tag)
}

context(@Named("title") strings: Strings)
@ContributesProjection(AppScope::class)
@Composable
private fun UnusedUi(state: Unused) {
    error(strings.prefix)
}

@DependencyGraph(AppScope::class)
interface Graph : ProjectionRegistry {
    @Provides
    @Named("title")
    fun strings(): Strings {
        constructions++
        return Strings("Search: ")
    }

    @DependencyGraph.Factory
    fun interface Factory {
        fun create(@Provides projectionHost: ProjectionHost, @Provides recorder: Recorder): Graph
    }
}

fun exerciseProjections() {
    transformTest {
        val host = ProjectionHost()
        val recorder = Recorder()
        val factory = createGraphFactory<Graph.Factory>()
        val graph = factory.create(host, recorder)
        // The graph uses a published internal leaf from another package and module.
        val initial = initialSearch()
        val keys = graph.projections.keys
        check(keys == setOf(
            Panel::class, initial::class, Search.Results::class, Search.Failed::class,
            History::class, Suggestions::class, Unused::class,
        )) { keys }
        var result by mutableStateOf(initial)
        val state = transform<Panel?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            syzygy(createGraph = { graph }) { Panel(result) }
        }
        advance()
        check(constructions == 0)
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            state.value?.let { host.Project(it) }
        }
        advance()
        check(constructions == 1)
        result = Search.Results(1)
        advance()
        // Different type arguments share one lazy renderer from the private projection.
        result = Search.Results("two")
        advance()
        check(constructions == 2)
        check(recorder.values == listOf("Search: loading" to tag, "Search: 1" to tag, "Search: two" to tag)) {
            recorder.values
        }
    }
}
