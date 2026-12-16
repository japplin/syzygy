package syzygy.sample

import androidx.appstate.transform.testing.transformTest
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.job
import syzygy.projection.ProjectionHost

class AppPresentationTest {
    @Test
    fun firstStateIsReadyImmediatelyAndNavigationReusesItsGraph() = transformTest {
        val factory = appGraphFactory(ProjectionHost())
        var creations = 0
        val state = createAppPresentation({ factory().also { creations++ } }, backgroundScope)

        assertEquals(Destination.Home, state.value.entry.route)
        (state.value.screen as HomeState).onOpenProfile()
        advance()
        assertEquals(Destination.Profile, state.value.entry.route)
        assertEquals(1, creations)
    }

    @Test
    fun failedFirstPresentationStopsTheRunner() = transformTest {
        val failure = IllegalStateException("graph creation failed")
        val thrown = assertFailsWith<IllegalStateException> {
            createAppPresentation({ throw failure }, backgroundScope)
        }
        assertSame(failure, thrown)
        advance()
        assertFalse(backgroundScope.coroutineContext.job.children.any())
    }

    @Test
    fun dismissedDialogCannotSaveOrDismissANewDraft() = transformTest {
        val state = createAppPresentation(appGraphFactory(ProjectionHost()), backgroundScope)
        (state.value.screen as HomeState).onOpenProfile()
        advance()
        (state.value.screen as ProfileState).onOpenSettings()
        advance()
        fun settings() = state.value.screen as SettingsState

        settings().onOpenRename()
        advance()
        val old = checkNotNull(settings().rename)
        old.draft.setTextAndPlaceCursorAtEnd("Discarded")
        old.onDismiss()
        advance()
        assertNull(settings().rename)

        settings().onOpenRename()
        advance()
        checkNotNull(settings().rename).draft.setTextAndPlaceCursorAtEnd("New draft")
        old.onSave()
        old.onDismiss()
        advance()
        assertEquals("Ada", settings().displayName)
        assertEquals("New draft", settings().rename?.draft?.text?.toString())
    }

    @Test
    fun returningHomeStartsANewTimer() = transformTest {
        val graph = appGraphFactory(ProjectionHost()).invoke()
        val presentation = createAppPresentation({ graph }, backgroundScope)
        assertNull(graph.backStrategy.backAction())

        val home = presentation.value.screen as HomeState
        assertEquals("Hello, Ada", home.greeting)
        assertEquals(0, home.secondsOnScreen)

        advanceTimeBy(1.seconds)
        advance()
        val updatedHome = presentation.value.screen as HomeState
        assertEquals(1, updatedHome.secondsOnScreen)

        updatedHome.onOpenProfile()
        advance()
        val profile = presentation.value
        assertEquals(Destination.Profile, profile.entry.route)

        checkNotNull(graph.backStrategy.backAction()).invoke()
        advance()
        val returnedHome = presentation.value.screen as HomeState
        assertEquals(0, returnedHome.secondsOnScreen)
    }
}
