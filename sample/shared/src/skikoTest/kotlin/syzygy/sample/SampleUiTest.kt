package syzygy.sample

import androidx.compose.ui.test.ComposeUiTest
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
import kotlin.test.Test
import kotlin.test.assertTrue
import syzygy.projection.BackHost

@OptIn(ExperimentalTestApi::class)
class SampleUiTest {
    @Test
    fun backDiscardsTheDraftAndKeepsSettingsOpen() = runComposeUiTest {
        val back = openRename()
        onNode(hasSetTextAction()).performTextReplacement("Draft")
        awaitText("Draft")
        runOnIdle { assertTrue(back.dispatchBack()) }
        awaitDismissal()
        onNodeWithText("Settings").assertExists()
        onNodeWithText("Ada").assertExists()

        onNodeWithText("Rename").performClick()
        awaitText("Rename profile")
        onNodeWithText("Draft").assertDoesNotExist()
    }

    @Test
    fun savedNameSurvivesBackToHome() = runComposeUiTest {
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

    private fun ComposeUiTest.openRename(): BackHost {
        val back = BackHost()
        setContent { SampleRoot(back) }
        awaitText("Hello, Ada")
        onNodeWithText("Open Profile").performClick()
        awaitText("Profile of Ada")
        onNodeWithText("Open Settings").performClick()
        awaitText("Settings")
        onNodeWithText("Rename").performClick()
        awaitText("Rename profile")
        return back
    }

    // The presentation runs in its own composition, outside the UI test clock.
    private fun ComposeUiTest.awaitText(text: String) {
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun ComposeUiTest.awaitDismissal() {
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Rename profile").fetchSemanticsNodes().isEmpty() }
    }
}
