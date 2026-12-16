package syzygy

import androidx.compose.runtime.retain.RetainObserver
import dev.zacsweers.metro.ExperimentalMetroApi
import dev.zacsweers.metro.ExperimentalMetroCoroutinesApi
import dev.zacsweers.metro.SuspendCloseableGraph
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@PublishedApi
@OptIn(ExperimentalMetroApi::class, ExperimentalMetroCoroutinesApi::class)
internal class GraphLifetime<Graph : Any>(
    val graph: Graph,
    parent: GraphLifetime<*>?,
    private val cleanupContext: CoroutineContext,
) : RetainObserver {
    private val parentReference = parent?.retainGraph?.invoke()
    private val lifetime = AlignmentLifetime(::close)
    val retainGraph: () -> AutoCloseable = lifetime::retain

    override fun onRetained() = Unit

    override fun onEnteredComposition() = Unit

    override fun onExitedComposition() = Unit

    override fun onRetired() = lifetime.release()

    override fun onUnused() = lifetime.release()

    private fun close() {
        if (graph is SuspendCloseableGraph) {
            CoroutineScope(cleanupContext).launch {
                parentReference.use { graph.close() }
            }
        } else {
            parentReference.use { (graph as? AutoCloseable)?.close() }
        }
    }
}
