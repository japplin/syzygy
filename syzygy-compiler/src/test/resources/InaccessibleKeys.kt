package invalid

import androidx.compose.runtime.Composable
import dev.zacsweers.metro.AppScope
import feature.ExternalState
import syzygy.projection.ContributesProjection

private class PrivateState

@ContributesProjection(AppScope::class)
@Composable
private fun PrivateScreen(state: PrivateState) {}

sealed interface Screen {
    data object Available : Screen
    sealed interface Result : Screen
}

private data object Hidden : Screen.Result

private class Outer {
    class Inner {
        data object Nested : Screen.Result
    }
}

open class Container {
    protected data object Restricted : Screen
}

@ContributesProjection(AppScope::class)
@Composable
fun ScreenUi(state: Screen) {}

// An invalid hierarchy must not reserve the key for its accessible sibling.
@ContributesProjection(AppScope::class)
@Composable
fun AvailableUi(state: Screen.Available) {}

@ContributesProjection(AppScope::class)
@Composable
fun ExternalUi(state: ExternalState) {}
