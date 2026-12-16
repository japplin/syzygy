package syzygy.sample

import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextRange
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class SampleUiTest {
    // Transform sends snapshot notifications on Main. Run those notifications on the
    // same clock as layout and semantics, including when this class runs in isolation.
    private val dispatcher = StandardTestDispatcher()
    private val config = ComposeUiTestConfig(effectContext = dispatcher)

    @BeforeTest
    fun useTestClockForPresentation() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun restoreMain() {
        Dispatchers.resetMain()
    }

    @Test
    fun backDiscardsTheDraftAndKeepsSettingsOpen() = runComposeUiTest(config) {
        val back = openRename()
        onNode(hasSetTextAction()).performTextReplacement("Draft")
        awaitText("Draft")
        runOnIdle { back.backCompleted() }
        awaitDismissal()
        onNodeWithText("Settings").assertExists()
        onNodeWithText("Ada").assertExists()

        onNodeWithText("Rename").performClick()
        awaitText("Rename profile")
        onNodeWithText("Draft").assertDoesNotExist()
    }

    @Test
    fun savedNameSurvivesBackToHome() = runComposeUiTest(config) {
        openRename()
        val field = onNode(hasSetTextAction())
        field.performClick()
        field.performTextInputSelection(TextRange(0, "Ada".length))
        field.performTextInput("G")
        field.performTextInput("race")
        awaitText("Grace")
        onNodeWithText("Save").performClick()
        awaitDismissal()

        onNodeWithText("Back").performClick()
        awaitText("Profile of Grace")
        onNodeWithText("Back").performClick()
        awaitText("Hello, Grace")
        onNodeWithText("Back").assertDoesNotExist()
    }

    private fun ComposeUiTest.openRename(): DirectNavigationEventInput {
        val back = DirectNavigationEventInput()
        setContent {
            val dispatcher = checkNotNull(LocalNavigationEventDispatcherOwner.current).navigationEventDispatcher
            DisposableEffect(dispatcher) {
                dispatcher.addInput(back)
                onDispose { dispatcher.removeInput(back) }
            }
            SampleRoot()
        }
        awaitText("Hello, Ada")
        onNodeWithText("Open Profile").performClick()
        awaitText("Profile of Ada")
        onNodeWithText("Open Settings").performClick()
        awaitText("Settings")
        onNodeWithText("Rename").performClick()
        awaitText("Rename profile")
        return back
    }

    // Wait for the presentation and UI compositions to agree.
    private fun ComposeUiTest.awaitText(text: String) {
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun ComposeUiTest.awaitDismissal() {
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Rename profile").fetchSemanticsNodes().isEmpty() }
    }
}
