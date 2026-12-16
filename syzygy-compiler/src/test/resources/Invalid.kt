package invalid

import androidx.compose.runtime.Composable
import dev.zacsweers.metro.AppScope
import syzygy.projection.ContributesProjection

data object State
interface Open

@ContributesProjection(AppScope::class) fun Missing(state: State) {}
@ContributesProjection(AppScope::class) @Composable fun Output(state: State): Int = 1
@ContributesProjection(AppScope::class) @Composable fun Nullable(state: State?) {}
@ContributesProjection(AppScope::class) @Composable fun Extra(state: State, extra: Int) {}
@ContributesProjection(AppScope::class) @Composable fun Interface(state: Open) {}
@ContributesProjection(AppScope::class) @Composable fun First(state: State) {}
@ContributesProjection(AppScope::class) @Composable fun Second(state: State) {}
