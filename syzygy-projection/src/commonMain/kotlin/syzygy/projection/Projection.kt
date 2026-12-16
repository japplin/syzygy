package syzygy.projection

import androidx.compose.animation.ContentTransform
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import dev.zacsweers.metro.DefaultBinding
import kotlin.reflect.KClass
import syzygy.AlignmentStrategy

/** Renders an output in the UI composition. */
@DefaultBinding<Projection<*>>
interface Projection<Output : Any> {
    @Composable
    fun project(output: Output)
}

/** Implemented by graphs that expose their complete projection map, including inherited bindings. */
interface ProjectionRegistry : AlignmentStrategy {
    /** The shared host supplied to the presentation tree and its UI by the application. */
    val projectionHost: ProjectionHost

    /** Each key is the exact output class handled by its projection. */
    val projections: Map<KClass<*>, Projection<*>>

    /** One rule per output class in this graph. The set may include inherited Metro bindings. */
    val projectionTransitions: Set<ProjectionTransition<*>> get() = emptySet()

    @Composable
    override fun <Result> align(
        retainGraph: () -> AutoCloseable,
        content: @Composable () -> Result,
    ): Result = projectionHost.align(this, retainGraph, content)
}

internal val LocalPresentation = staticCompositionLocalOf<ProjectionSnapshot?> { null }
internal val LocalRendering = compositionLocalOf<ProjectionSnapshot?> { null }

/** Compare registrations and remember keys by instance even when the output has structural equality. */
internal class OutputIdentity(val value: Any) {
    override fun equals(other: Any?): Boolean = other is OutputIdentity && value === other.value
    override fun hashCode(): Int = value.hashCode()
}

/** True for the current rendering. Outgoing projections and their descendants receive false. */
val LocalProjectionActive = compositionLocalOf { true }

/** Renders a child state inside a projection. Use [ProjectionHost.Project] for the root. */
@Composable
fun Project(output: Any) = ProjectOutput(output, host = null)

@Composable
internal fun ProjectOutput(output: Any, host: ProjectionHost?) {
    check(LocalPresentation.current == null) { "Render projections in a separate UI composition." }
    val parent = if (host == null) LocalRendering.current else null
    val projectionHost = checkNotNull(host ?: parent?.host) {
        "Render the root with the ProjectionHost that recorded it."
    }
    val frame = projectionHost.resolve(output, parent)
    if (frame.hasTransition) frame.registry.KeepOpen()
    ProjectWithTransitions(frame)
}

internal class ProjectionFrame(private val value: Any, val registry: ProjectionSnapshot) {
    @Suppress("UNCHECKED_CAST")
    private val type = value::class as KClass<Any>
    private val projection = checkNotNull(registry.find(type)) {
        "The current graph has no projection for ${type.simpleName}."
    }
    private val transition = registry.findTransition(type)
    val hasTransition: Boolean get() = transition != null

    fun transformFrom(old: ProjectionFrame): ContentTransform? =
        if (old.type == type) transition?.transform(old.value, value) else null

    @Composable
    fun Render(active: Boolean) {
        registry.KeepOpen()
        CompositionLocalProvider(
            LocalRendering provides registry,
            LocalProjectionActive provides (active && LocalProjectionActive.current),
        ) {
            projection.project(value)
        }
    }
}

internal class ProjectionSnapshot(
    val host: ProjectionHost,
    private val parent: ProjectionSnapshot?,
    projections: Map<KClass<*>, Projection<*>>,
    transitions: Set<ProjectionTransition<*>>,
    private val retainGraph: () -> AutoCloseable,
) {
    private val entries = projections.toMap()
    private val transitionEntries = buildMap {
        for ((type, rules) in transitions.groupBy { it.outputType }) {
            val local = rules.filterNot { parent?.hasTransitionBinding(it) == true }
            // Metro may recreate inherited contributions when it constructs a complete set.
            // A single new rule is always a valid override, even with the same implementation.
            val candidates = if (local.size <= 1) local else local.filterNot { rule ->
                rule !is LambdaTransition<*> &&
                    local.none { it !== rule && it::class == rule::class } &&
                    parent?.hasTransitionBinding(rule, byClass = true) == true
            }
            check(candidates.size <= 1) {
                "Multiple projection transitions for ${type.simpleName} in the same alignment."
            }
            candidates.singleOrNull()?.let { put(type, it) }
        }
    }

    // Recognize when an ancestor returns a result already registered by a descendant.
    fun includes(ancestor: ProjectionSnapshot): Boolean =
        this === ancestor || parent?.includes(ancestor) == true

    @Suppress("UNCHECKED_CAST")
    fun <Output : Any> find(type: KClass<Output>): Projection<Output>? =
        entries[type] as? Projection<Output>

    @Suppress("UNCHECKED_CAST")
    fun <Output : Any> findTransition(type: KClass<Output>): ProjectionTransition<Output>? =
        transitionEntries[type] as? ProjectionTransition<Output> ?: parent?.findTransition(type)

    private fun hasTransitionBinding(rule: ProjectionTransition<*>, byClass: Boolean = false): Boolean {
        val entry = transitionEntries[rule.outputType]
        return entry === rule ||
            (entry is LambdaTransition<*> && rule is LambdaTransition<*> && entry.block === rule.block) ||
            (byClass && entry != null && entry::class == rule::class) ||
            parent?.hasTransitionBinding(rule, byClass) == true
    }

    @Composable
    fun KeepOpen() {
        // Acquire before calling the renderer and release even if Compose abandons this pass.
        remember(this) { ProjectionReference(retainGraph()) }
    }
}

private class ProjectionReference(private val reference: AutoCloseable) : RememberObserver {
    override fun onRemembered() = Unit
    override fun onForgotten() = reference.close()
    override fun onAbandoned() = reference.close()
}
