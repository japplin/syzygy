package syzygy.projection

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import dev.zacsweers.metro.DefaultBinding
import kotlin.reflect.KClass

/** Chooses how to animate between two values of the same output class. */
@DefaultBinding<ProjectionTransition<*>>
interface ProjectionTransition<Output : Any> {
    val outputType: KClass<Output>

    /** Runs during composition. Returns null to update the existing rendering in place. */
    fun transform(old: Output, new: Output): ContentTransform?
}

/** Creates a rule to contribute to a [ProjectionRegistry]. */
inline fun <reified Output : Any> projectionTransition(
    noinline transform: (old: Output, new: Output) -> ContentTransform?,
): ProjectionTransition<Output> = LambdaTransition(Output::class, transform)

@PublishedApi
internal class LambdaTransition<Output : Any>(
    override val outputType: KClass<Output>,
    val block: (Output, Output) -> ContentTransform?,
) : ProjectionTransition<Output> {
    override fun transform(old: Output, new: Output): ContentTransform? = block(old, new)
}

@Composable
internal fun ProjectWithTransitions(frame: ProjectionFrame, modifier: Modifier) {
    val history = remember { ProjectionHistory() }
    val previous = history.target
    val next = remember(frame) {
        val old = previous?.content
        // A plain local row cannot move into AnimatedContent. Replace it in place
        // when the slot starts rendering a graph-owned output.
        val transform = if (old?.movable == true) frame.transformFrom(old.frame) else null
        val content = if (old != null && transform == null && (old.movable || !frame.movable)) {
            old
        } else {
            ProjectionContent(frame, transform)
        }
        ProjectionTarget(content, animated = transform != null || previous?.animated == true)
    }

    SideEffect {
        next.content.frame = frame
        history.target = next
    }

    if (next.animated) {
        val state = remember { MutableTransitionState(previous?.content ?: next.content) }
        state.targetState = next.content
        rememberTransition(state, label = "Projection").AnimatedContent(
            transitionSpec = { targetState.transform ?: NoProjectionAnimation },
        ) { content ->
            val active = content === next.content
            content.render(if (active) frame else content.frame, active, modifier)
        }
    } else {
        next.content.render(frame, true, modifier)
    }
}

private val NoProjectionAnimation = ContentTransform(
    EnterTransition.None,
    ExitTransition.None,
    sizeTransform = null,
)

private class ProjectionHistory {
    var target: ProjectionTarget? = null
}

private class ProjectionTarget(val content: ProjectionContent, val animated: Boolean)

private class ProjectionContent(var frame: ProjectionFrame, val transform: ContentTransform?) {
    private val content: @Composable (ProjectionFrame, Boolean, Modifier) -> Unit = { shown, active, modifier ->
        shown.Render(active, modifier)
    }

    val movable = frame.movable
    val render = if (movable) movableContentOf(content) else content
}
