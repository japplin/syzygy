package example

import androidx.compose.runtime.Composable
import dev.zacsweers.metro.AppScope
import syzygy.projection.ContributesProjection

enum class Mode {
    Default,
    Custom { override fun label() = "Custom label" };

    open fun label() = name
}

@ContributesProjection(AppScope::class)
@Composable
fun ModeScreen(state: Mode) {}

enum class Plain { One, Two }

@ContributesProjection(AppScope::class)
@Composable
fun PlainScreen(state: Plain) {}
