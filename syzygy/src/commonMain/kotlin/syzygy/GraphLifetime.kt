package syzygy

import androidx.compose.runtime.retain.RetainObserver
import dev.zacsweers.metro.ExperimentalMetroApi
import dev.zacsweers.metro.ExperimentalMetroCoroutinesApi
import dev.zacsweers.metro.SuspendCloseableGraph
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineExceptionHandler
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

    override fun onRetired() = releaseFromComposition()

    override fun onUnused() = releaseFromComposition()

    private fun releaseFromComposition() {
        try {
            lifetime.release()
        } catch (failure: Throwable) {
            // Throwing from a Compose observer skips the remaining siblings and ancestors.
            // Explicit hold.close() still propagates directly to the caller.
            val handler = cleanupContext[CoroutineExceptionHandler]
            if (handler != null) {
                try {
                    handler.handleException(cleanupContext, failure)
                    return
                } catch (reporting: Throwable) {
                    failure.addSuppressed(reporting)
                }
            }
            failure.printStackTrace()
        }
    }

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
