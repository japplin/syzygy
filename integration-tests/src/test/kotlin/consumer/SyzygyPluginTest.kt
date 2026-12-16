package consumer

import dev.zacsweers.metro.createGraphFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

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
}
