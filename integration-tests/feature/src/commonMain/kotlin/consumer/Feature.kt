package consumer

import androidx.compose.runtime.Composable
import dev.zacsweers.metro.AppScope
import syzygy.projection.ContributesProjection

data object FeatureState
class FeatureDependency

context(_: FeatureDependency)
@ContributesProjection(AppScope::class)
@Composable
fun Screen(state: FeatureState) {}
