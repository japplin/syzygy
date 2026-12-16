package consumer

import androidx.appstate.transform.testing.transformTest
import androidx.appstate.transform.transform
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import dev.zacsweers.metro.createGraphFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import syzygy.projection.ProjectionHost
import syzygy.syzygy

class SyzygyPluginTest {
    @Test
    fun graphRendersFeatureWithOneLazyDependency() = transformTest {
        val host = ProjectionHost()
        val recorder = Recorder()
        val factory = createGraphFactory<AppGraph.Factory>()
        val presentation = transform<AppState?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            syzygy(createGraph = { factory.create(host, recorder) }) { AppState }
        }
        advance()
        assertTrue(recorder.created.isEmpty())

        val modifier = mutableStateOf<Modifier>(Modifier)
        transform(Unit, scope = backgroundScope, dispatcher = testDispatcher) {
            presentation.value?.let { host.Project(it, modifier.value) }
        }
        advance()
        val marker = object : Modifier.Element {}
        modifier.value = marker
        advance()
        assertEquals(listOf(Modifier, marker), recorder.created.single().rendered)
    }
}
