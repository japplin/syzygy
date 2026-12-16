package syzygy.projection

import androidx.compose.animation.ContentTransform
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import dev.zacsweers.metro.DefaultBinding
import kotlin.reflect.KClass
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import syzygy.AlignmentStrategy

/** Renders an output in the UI composition. */
@DefaultBinding<Projection<*>>
interface Projection<Output : Any> {
    @Composable
    fun project(output: Output, modifier: Modifier)
}

/** Implemented by graphs that expose their complete projection map, including inherited bindings. */
interface ProjectionRegistry : AlignmentStrategy {
    /** The shared host supplied to the presentation tree and its UI by the application. */
    val projectionHost: ProjectionHost

    /** Keys are exact output classes. A projection is created on its first rendering. */
    val projections: Map<KClass<*>, Lazy<Projection<*>>>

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

/** True for the current rendering. Outgoing projections and their descendants receive false. */
val LocalProjectionActive = compositionLocalOf { true }

/** Renders a child state inside a projection. Use [ProjectionHost.Project] for the root. */
@Composable
fun Project(output: Any, modifier: Modifier = Modifier) = ProjectOutput(output, modifier, host = null)

@Composable
internal fun ProjectOutput(output: Any, modifier: Modifier, host: ProjectionHost?) {
    check(LocalPresentation.current == null) { "Render projections in a separate UI composition." }
    val parent = if (host == null) LocalRendering.current else null
    val projectionHost = checkNotNull(host ?: parent?.host) {
        "Render the root with the ProjectionHost that recorded it."
    }
    val frame = projectionHost.resolve(output, parent) ?: return
    ProjectWithTransitions(frame, modifier)
}

internal class ProjectionFrame private constructor(
    private val value: Any,
    private val registry: ProjectionSnapshot,
    val owner: ProjectionRegistration?,
) {
    constructor(owner: ProjectionRegistration) : this(owner.output.value, owner.registry, owner)
    constructor(value: Any, parent: ProjectionSnapshot) : this(value, parent, null)

    @Suppress("UNCHECKED_CAST")
    private val type = value::class as KClass<Any>
    private val transition = registry.findTransition(type)
    // An incoming graph can supply the first rule. Ordinary local rows without
    // rules stay inline so their effects run in order with the enclosing renderer.
    val movable = owner != null || transition != null

    fun transformFrom(old: ProjectionFrame): ContentTransform? =
        if (old.type == type) transition?.transform(old.value, value) else null

    @Composable
    fun Render(active: Boolean, modifier: Modifier) = key(registry) {
        // Metro can construct graph dependencies inside Lazy.value. Hold the graph through
        // initialization as well as rendering, and dispose effects before releasing it.
        registry.KeepOpen()
        val projection = checkNotNull(registry.find(type)) {
            "The current graph has no projection for ${type.simpleName}."
        }
        val current = active && LocalProjectionActive.current
        registry.HandleBack(LocalRendering.current, value, current)
        CompositionLocalProvider(
            LocalRendering provides registry,
            LocalProjectionActive provides current,
        ) {
            projection.project(value, modifier)
        }
    }
}

internal class ProjectionSnapshot(
    val host: ProjectionHost,
    val parent: ProjectionSnapshot?,
    private val projections: Map<KClass<*>, Lazy<Projection<*>>>,
    transitions: Set<ProjectionTransition<*>>,
    private val retainGraph: () -> AutoCloseable,
    val back: AlignedBack? = null,
) {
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

    // A root lookup searches the whole host. Nested lookups stay in the rendering branch.
    fun isInBranch(ancestor: ProjectionSnapshot?): Boolean =
        ancestor == null || this === ancestor || parent?.isInBranch(ancestor) == true

    // Registration runs in presentation. Only the UI should initialize a projection.
    fun supports(type: KClass<*>): Boolean = type in projections

    @Suppress("UNCHECKED_CAST")
    fun <Output : Any> find(type: KClass<Output>): Projection<Output>? =
        projections[type]?.value as? Projection<Output>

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
        val scope = rememberCoroutineScope()
        remember(this) { reference(scope) }
    }

    fun reference(scope: CoroutineScope) = ProjectionReference(retainGraph(), scope)
}

internal class ProjectionReference(
    private val reference: AutoCloseable,
    private val scope: CoroutineScope,
) : RememberObserver {
    override fun onRemembered() = Unit
    override fun onForgotten() = release()
    override fun onAbandoned() = release()

    fun release() {
        try {
            reference.close()
        } catch (failure: Throwable) {
            // The UI can be the final owner. Let Compose finish disposing its other holds.
            val context = scope.coroutineContext
            val handler = context[CoroutineExceptionHandler]
            if (handler != null) {
                try {
                    handler.handleException(context, failure)
                    return
                } catch (reporting: Throwable) {
                    failure.addSuppressed(reporting)
                }
            }
            failure.printStackTrace()
        }
    }
}
