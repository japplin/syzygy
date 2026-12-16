package invalid

import androidx.compose.runtime.Composable
import dev.zacsweers.metro.AppScope
import syzygy.projection.ContributesProjection

class Member {
    @ContributesProjection(AppScope::class) @Composable fun Nested(state: String) {}
}

fun enclosing() {
    @ContributesProjection(AppScope::class) @Composable fun Local(state: String) {}
}
