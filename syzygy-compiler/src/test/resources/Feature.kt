package example

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Named
import syzygy.projection.ContributesProjection

sealed interface Search {
    sealed interface Finished : Search
    data class Results<T>(val count: T) : Finished
    data object Failed : Finished
}

@PublishedApi internal data object Loading : Search
fun initialSearch(): Search = Loading

class Strings(val prefix: String)
class Recorder {
    val values = mutableListOf<Pair<String, Modifier>>()
}

context(@Named("title") strings: Strings, _: Recorder)
@ContributesProjection(scope = AppScope::class)
@Composable
private fun SearchScreen(state: Search, modifier: Modifier = Modifier) {
    val text = when (state) {
        Loading -> "loading"
        is Search.Results<*> -> state.count.toString()
        Search.Failed -> "error"
    }
    Label(strings.prefix + text, modifier)
}

context(recorder: Recorder)
@Composable
private fun Label(text: String, modifier: Modifier) {
    SideEffect { recorder.values += text to modifier }
}
