package syzygy.sample

import androidx.appstate.transform.transform
import androidx.compose.runtime.State
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import syzygy.syzygy

internal fun createAppPresentation(
    createGraph: () -> AppGraph,
    scope: CoroutineScope,
    dispatcher: CoroutineDispatcher,
): State<AppUiState?> {
    return transform(initialValue = null, scope = scope, dispatcher = dispatcher) {
        syzygy(createGraph = createGraph) { graph ->
            graph.presenter.present()
        }
    }
}
