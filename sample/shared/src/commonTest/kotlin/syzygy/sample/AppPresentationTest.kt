package syzygy.sample

import androidx.appstate.transform.testing.transformTest
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds
import syzygy.projection.ProjectionHost

class AppPresentationTest {
    @Test
    fun dismissedDialogCannotSaveOrDismissANewDraft() = transformTest {
        val state = createAppPresentation(appGraphFactory(ProjectionHost()), backgroundScope, testDispatcher)
        advance()
        (checkNotNull(state.value).screen as HomeState).onOpenProfile()
        advance()
        (checkNotNull(state.value).screen as ProfileState).onOpenSettings()
        advance()
        fun settings() = checkNotNull(state.value).screen as SettingsState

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
        val presentation = createAppPresentation({ graph }, backgroundScope, testDispatcher)
        assertNull(graph.backStrategy.backAction())

        advance()
        val home = checkNotNull(presentation.value).screen as HomeState
        assertEquals("Hello, Ada", home.greeting)
        assertEquals(0, home.secondsOnScreen)

        advanceTimeBy(1.seconds)
        advance()
        val updatedHome = checkNotNull(presentation.value).screen as HomeState
        assertEquals(1, updatedHome.secondsOnScreen)

        updatedHome.onOpenProfile()
        advance()
        val profile = checkNotNull(presentation.value)
        assertEquals(Destination.Profile, profile.entry.route)

        checkNotNull(graph.backStrategy.backAction()).invoke()
        advance()
        val returnedHome = checkNotNull(presentation.value).screen as HomeState
        assertEquals(0, returnedHome.secondsOnScreen)
    }
}
