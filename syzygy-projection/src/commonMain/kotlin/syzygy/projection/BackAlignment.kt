package syzygy.projection

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState

/** Supplies Back for one Syzygy. Read observable state here and defer mutations to the action. */
fun interface BackStrategy {
    /** Called during presentation. Return null to let an ancestor handle Back. */
    fun backAction(): (() -> Unit)?
}

/** Optional capability of a [ProjectionRegistry]. Its active children get first chance at Back. */
interface BackAlignment {
    val backStrategy: BackStrategy
}

// Keep the action with its presentation, including when the UI still holds an older
// rendering of the same graph. Strategy updates need not change the output instance.
internal class AlignedBack(private val alignment: BackAlignment) {
    private class Action(val output: Any, val run: () -> Unit)
    private var action by mutableStateOf<Action?>(null)

    @Composable
    @NonSkippableComposable
    fun Publish(output: Any?) {
        val next = if (output == null) null else alignment.backStrategy.backAction()?.let { Action(output, it) }
        DisposableEffect(this) { onDispose { action = null } }
        SideEffect { action = next }
    }

    @Composable
    fun Handle(output: Any, active: Boolean) {
        if (LocalNavigationEventDispatcherOwner.current == null) return
        // Keep the registration in place when eligibility changes so re-enabling
        // a parent never puts it ahead of an already composed child.
        NavigationBackHandler(
            state = rememberNavigationEventState(NavigationEventInfo.None),
            isBackEnabled = active && current(output) != null,
            onBackCompleted = { if (active) current(output)?.invoke() },
        )
    }

    private fun current(output: Any): (() -> Unit)? =
        action?.takeIf { it.output === output }?.run
}

// Forwarding a child's result can skip graph boundaries in the rendering tree.
// Visit those boundaries in order. Only a graph that presented this exact result
// can enable its handler. Local rows in the same registry add no handlers.
@Composable
internal fun ProjectionSnapshot.HandleBack(parentRendering: ProjectionSnapshot?, output: Any, active: Boolean) {
    if (this === parentRendering) return
    parent?.HandleBack(parentRendering, output, active)
    back?.Handle(output, active)
}
