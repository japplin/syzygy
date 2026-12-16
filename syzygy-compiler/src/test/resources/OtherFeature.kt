package example

import androidx.compose.runtime.Composable
import dev.zacsweers.metro.AppScope
import syzygy.projection.ContributesProjection

data object History
data object Suggestions

// Same package and function name as Feature.kt, plus an overload in this module.
@ContributesProjection(AppScope::class)
@Composable
fun SearchScreen(state: History) {}

@ContributesProjection(AppScope::class)
@Composable
fun SearchScreen(state: Suggestions) {}
