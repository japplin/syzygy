package consumer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import dev.zacsweers.metro.AppScope
import syzygy.projection.ContributesProjection

data object FeatureState
class FeatureDependency {
    val rendered = mutableListOf<Modifier>()
}

context(dependency: FeatureDependency)
@ContributesProjection(AppScope::class)
@Composable
fun Screen(state: FeatureState, modifier: Modifier = Modifier) {
    SideEffect { dependency.rendered += modifier }
}
