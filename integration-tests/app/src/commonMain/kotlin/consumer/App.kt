package consumer

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Provides
import syzygy.projection.ContributesProjection
import syzygy.projection.Project
import syzygy.projection.ProjectionHost
import syzygy.projection.ProjectionRegistry

data object AppState

@ContributesProjection(AppScope::class)
@Composable
fun Screen(state: AppState, modifier: Modifier = Modifier) {
    Project(FeatureState, modifier)
}

class Recorder {
    val created = mutableListOf<FeatureDependency>()
}

@DependencyGraph(AppScope::class)
interface AppGraph : ProjectionRegistry {
    @Provides
    fun dependency(recorder: Recorder): FeatureDependency =
        FeatureDependency().also { recorder.created += it }

    @DependencyGraph.Factory
    fun interface Factory {
        fun create(@Provides host: ProjectionHost, @Provides recorder: Recorder): AppGraph
    }
}
