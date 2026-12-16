package syzygy.sample

import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import syzygy.projection.BackHost

fun main() = application {
    val back = remember { BackHost() }
    Window(
        onCloseRequest = ::exitApplication,
        title = "Syzygy",
        state = rememberWindowState(width = 520.dp, height = 640.dp),
        onPreviewKeyEvent = { event ->
            event.key == Key.Escape && event.type == KeyEventType.KeyDown && back.dispatchBack()
        },
    ) {
        SampleRoot(back)
    }
}
