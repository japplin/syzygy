package syzygy.sample

import androidx.appstate.transform.RunnableTransformScope
import androidx.compose.runtime.State
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import syzygy.syzygy

internal fun createAppPresentation(
    createGraph: () -> AppGraph,
    scope: CoroutineScope,
): State<AppUiState> {
    val transforms = RunnableTransformScope()
    // Start run() inline so launchTransform can compose the first value immediately.
    val runner = scope.launch(start = CoroutineStart.UNDISPATCHED) { transforms.run() }
    return try {
        transforms.launchTransform {
            syzygy(createGraph = createGraph) { graph ->
                graph.presenter.present()
            }
        }
    } catch (failure: Throwable) {
        runner.cancel()
        throw failure
    }
}
