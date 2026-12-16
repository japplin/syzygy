package syzygy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.currentRecomposeScope
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withCompositionLocal
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineExceptionHandler
import org.jetbrains.compose.reload.AfterHotReloadEffect
import org.jetbrains.compose.reload.DelicateHotReloadApi
import org.jetbrains.compose.reload.isHotReloadActive

/**
 * Creates or restores one graph for this alignment and passes it to [content].
 * [createGraph] transfers ownership to the alignment. Changing the factory or its captured
 * inputs does not replace a retained graph. Change [key] to start a new branch.
 *
 * Graphs implementing [AlignmentStrategy] wrap their own content. After children finish
 * closing and all holds are released, Syzygy calls Metro's suspending
 * `SuspendCloseableGraph.close()` or, for an [AutoCloseable] graph, its synchronous `close()`.
 *
 * @throws IllegalStateException if the result is [Unit]. Return presenter state directly,
 * including `null` when there is no state to present.
 */
@Composable
fun <Graph : Any, Result> syzygy(
    key: Any? = Unit,
    createGraph: () -> Graph,
    content: @Composable (Graph) -> Result,
): Result {
    val parent = LocalGraphLifetime.current
    return key(key, parent) {
        val lifetime = retainGraph(key, parent, createGraph)
        withCompositionLocal(LocalGraphLifetime provides lifetime) {
            val graph = lifetime.graph
            val result = if (graph is AlignmentStrategy) {
                graph.align(lifetime.retainGraph) { content(graph) }
            } else {
                content(graph)
            }
            // A Unit block can recompose independently and leave its caller's result stale.
            check(result !is Unit) { "syzygy content returned Unit. Return the presenter state directly." }
            result
        }
    }
}

/** An optional capability of a graph that provides context around its presentation. */
interface AlignmentStrategy {
    /**
     * Call [content] once and return its result. Each call to [retainGraph] keeps this graph
     * and its ancestors open until the returned handle is closed. Acquire a hold before the
     * graph starts closing. Closing the same handle more than once is safe.
     */
    @Composable
    fun <Result> align(
        retainGraph: () -> AutoCloseable,
        content: @Composable () -> Result,
    ): Result
}

// Previously compiled callers of inline syzygy still reference these helpers.
@PublishedApi
internal val LocalGraphLifetime = staticCompositionLocalOf<GraphLifetime<*>?> { null }

@PublishedApi
@Composable
@OptIn(DelicateHotReloadApi::class)
internal fun <Graph : Any> retainGraph(
    key: Any?,
    parent: GraphLifetime<*>?,
    createGraph: () -> Graph,
): GraphLifetime<Graph> {
    // Value-returning presenters share a restart scope outside the window's UI composition.
    // Refresh it once per root without changing keys or recreating retained graphs.
    if (parent == null && isHotReloadActive) {
        val presentation = currentRecomposeScope
        AfterHotReloadEffect { presentation.invalidate() }
    }
    val context = rememberCoroutineScope().coroutineContext
    return retain(key, parent) {
        // Keep the presenter's dispatcher and error handler, independently of its cancelled job.
        val dispatcher = context[ContinuationInterceptor] ?: EmptyCoroutineContext
        val handler = context[CoroutineExceptionHandler] ?: EmptyCoroutineContext
        GraphLifetime(createGraph(), parent, dispatcher + handler)
    }
}
