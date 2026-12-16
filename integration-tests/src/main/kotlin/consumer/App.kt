package consumer

import androidx.compose.runtime.Composable
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import syzygy.projection.ContributesProjection
import syzygy.projection.ProjectionHost
import syzygy.projection.ProjectionRegistry

data object AppState

@ContributesProjection(AppScope::class)
@Composable
fun Screen(state: AppState) {}

class Recorder {
    var creations = 0
}

@DependencyGraph(AppScope::class)
interface AppGraph : ProjectionRegistry {
    @Provides
    @SingleIn(AppScope::class)
    fun host(): ProjectionHost = ProjectionHost()

    @Provides fun dependency(recorder: Recorder): FeatureDependency {
        recorder.creations++
        return FeatureDependency()
    }

    @DependencyGraph.Factory
    fun interface Factory {
        fun create(@Provides recorder: Recorder): AppGraph
    }
}
