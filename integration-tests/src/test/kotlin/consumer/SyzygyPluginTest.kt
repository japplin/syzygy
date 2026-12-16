package consumer

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import dev.zacsweers.metro.createGraphFactory
import kotlin.coroutines.EmptyCoroutineContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import syzygy.syzygy

class SyzygyPluginTest {
    @Test
    fun jvmGraphDiscoversBothLocalAndMultiplatformBindingsWithoutManualDependencies() {
        val recorder = Recorder()
        val graph = createGraphFactory<AppGraph.Factory>().create(recorder)
        val entries = graph.projections
        assertEquals(setOf(AppState::class, FeatureState::class), entries.keys)
        assertEquals(0, recorder.creations)
        val entry = entries.getValue(FeatureState::class)
        assertSame(entry.value, entry.value)
        assertEquals(1, recorder.creations)
    }

    @Test
    fun rendersWithTheLibraryRuntimeWithoutAppStateTransform() {
        val recorder = Recorder()
        val graph = createGraphFactory<AppGraph.Factory>().create(recorder)
        val host = graph.projectionHost
        val recomposer = Recomposer(EmptyCoroutineContext)
        val presenter = Composition(NoOpApplier(), recomposer)
        val ui = Composition(NoOpApplier(), recomposer)
        try {
            presenter.setContent {
                val output = syzygy(createGraph = { graph }) { FeatureState }
                assertSame(FeatureState, output)
            }
            assertEquals(0, recorder.creations)
            ui.setContent { host.Project(FeatureState) }
            assertEquals(1, recorder.creations)
        } finally {
            ui.dispose()
            presenter.dispose()
            recomposer.cancel()
        }
    }

    private class NoOpApplier : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun onClear() = Unit
    }
}
