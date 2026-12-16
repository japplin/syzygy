package syzygy.sample

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import syzygy.projection.ProjectionHost

/** Owns the presentation composition independently of the UI rendering it. */
class SampleApp : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val host = ProjectionHost()
    private val presentation = createAppPresentation(appGraphFactory(host), scope, Dispatchers.Main.immediate)

    internal val isActive: Boolean get() = scope.isActive

    @Composable
    fun Content() {
        MaterialTheme {
            Surface(Modifier.fillMaxSize()) {
                Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
                    Column(Modifier.widthIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                        AppBar()
                        HorizontalDivider()
                        presentation.value?.let { state -> host.Project(state) }
                    }
                }
            }
        }
    }

    override fun close() = scope.cancel()
}

// Send toolbar taps through the same dispatcher as platform input.
private class ToolbarBack : NavigationEventInput() {
    var enabled by mutableStateOf(false)
        private set

    override fun onHasEnabledHandlersChanged(hasEnabledHandlers: Boolean) {
        enabled = hasEnabledHandlers
    }

    fun click() = dispatchOnBackCompleted()
}

@Composable
private fun AppBar() {
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    val back = remember(dispatcher) { ToolbarBack() }
    DisposableEffect(dispatcher) {
        dispatcher?.addInput(back)
        onDispose { dispatcher?.removeInput(back) }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Canvas(Modifier.size(28.dp)) {
            drawCircle(Brush.linearGradient(listOf(Color(0xFFFFDA99), Color(0xFFFF9175), Color(0xFFBA9DFF))))
            drawCircle(Color(0xFF100E17), radius = size.width * 0.37f, center = center * 1.07f)
        }
        Text("Syzygy", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        if (back.enabled) {
            TextButton(onClick = back::click) { Text("Back") }
        }
    }
}

@Composable
internal fun SampleRoot() {
    rememberSampleApp().Content()
}

// Android keeps its instance across Activity recreation. Other platforms own it in composition.
@Composable
internal fun rememberSampleApp(): SampleApp = remember { SampleAppOwner() }.app

private class SampleAppOwner : RememberObserver {
    val app = SampleApp()

    // Presentation starts during construction, before the first composition can commit.
    override fun onRemembered() = Unit
    override fun onForgotten() = app.close()
    override fun onAbandoned() = app.close()
}
