package syzygy.sample

import androidx.compose.ui.window.ComposeViewport

fun main() = ComposeViewport(configure = { enableBrowserWindowInsets = true }) {
    SampleRoot()
}
