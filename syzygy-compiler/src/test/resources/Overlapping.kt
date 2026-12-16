package invalid

import androidx.compose.runtime.Composable
import dev.zacsweers.metro.AppScope
import syzygy.projection.ContributesProjection

sealed interface Screen
data object A : Screen
data object B : Screen

@ContributesProjection(AppScope::class) @Composable fun FirstB(state: B) {}
@ContributesProjection(AppScope::class) @Composable fun All(state: Screen) {}
@ContributesProjection(AppScope::class) @Composable fun FirstA(state: A) {}
@ContributesProjection(AppScope::class) @Composable fun SecondB(state: B) {}
