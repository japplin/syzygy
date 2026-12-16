package syzygy.projection

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ControlledComposition
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotId
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.withCompositionLocal
import androidx.compose.ui.Modifier
import kotlin.concurrent.Volatile

/**
 * Shares projection registrations between a presenter composition and its UI.
 * Supply the same instance to every [ProjectionRegistry] in the tree and call [Project] in the UI.
 * Sibling Syzygies with the same projection parent must return distinct instances of projected state.
 */
class ProjectionHost {
    private val registrations = ProjectionRegistrations()

    // The pass guard covers the first render, before effects run. Track active presentation
    // compositions as well, since a sibling can recompose independently on a later pass.
    private val presenters = mutableStateMapOf<ControlledComposition, Int>()
    @Volatile private var presentationPass: SnapshotId? = null

    @Composable
    internal fun <Result> align(
        graph: ProjectionRegistry,
        retainGraph: () -> AutoCloseable,
        content: @Composable () -> Result,
    ): Result {
        check(LocalRendering.current == null) { "Present graphs in a separate presentation composition." }
        val parent = LocalPresentation.current
        check(parent == null || parent.host === this) { "Nested projection registries must share a ProjectionHost." }
        if (parent == null) {
            val composition = currentComposer.composition
            DisposableEffect(this, composition) {
                presenters[composition] = (presenters[composition] ?: 0) + 1
                onDispose {
                    val remaining = presenters.getValue(composition) - 1
                    if (remaining == 0) presenters.remove(composition) else presenters[composition] = remaining
                }
            }
        }
        val registry = retain(parent, retainGraph) {
            ProjectionSnapshot(this, parent, graph.projections, graph.projectionTransitions, retainGraph)
        }
        return withCompositionLocal(LocalPresentation provides registry) {
            val result = content()
            register(registry, result)
            presentationPass = Snapshot.current.snapshotId
            result
        }
    }

    @Composable
    @NonSkippableComposable
    private fun register(registry: ProjectionSnapshot, result: Any?) {
        if (result == null || !registry.supports(result::class)) return

        // A producer stays registered across value changes. Removing it on every update
        // would briefly let a concurrent UI mistake an equal sibling for a replacement.
        DisposableEffect(this, registry) {
            onDispose { registrations.remove(registry) }
        }
        val output = OutputIdentity(result)
        val publication = remember(this, registry, output) {
            Publication(registrations, registry, output)
        }
        // All replacements and sibling swaps have applied before validation runs.
        if (!publication.committed) SideEffect { registrations.validate(registry) }
    }

    /** Renders a returned output using the registry recorded by its alignment. */
    @Composable
    fun Project(output: Any, modifier: Modifier = Modifier) = ProjectOutput(output, modifier, this)

    @Composable
    internal fun resolve(output: Any, parent: ProjectionSnapshot?): ProjectionFrame {
        check(presentationPass != Snapshot.current.snapshotId && currentComposer.composition !in presenters) {
            "Render projections in a separate UI composition."
        }
        val identity = OutputIdentity(output)
        val rendering = remember(this, parent, identity) { LastRendering() }
        val previous = rendering.frame
        if (!LocalProjectionActive.current && previous != null) return previous

        // A registration change elsewhere need not recompose this rendering.
        val owner = remember(rendering) {
            derivedStateOf(structuralEqualityPolicy()) {
                registrations.find(identity, parent, rendering.owner)
            }
        }.value
        val frame = when {
            owner != null -> remember(owner) { ProjectionFrame(owner.output.value, owner.registry) }
            // The child may have left while the same instance is now a local row.
            parent != null && parent.supports(output::class) ->
                remember(parent, identity) { ProjectionFrame(output, parent) }
            previous != null -> return previous
            parent == null -> error("No graph registered ${output::class.simpleName} with this ProjectionHost.")
            else -> error("The current graph has no projection for ${output::class.simpleName}.")
        }
        if (frame !== previous) SideEffect {
            rendering.frame = frame
            rendering.owner = owner
        }
        return frame
    }
}

// Commit alongside other remembered values, before SideEffects, never on an abandoned pass.
private class Publication(
    private val registrations: ProjectionRegistrations,
    private val registry: ProjectionSnapshot,
    private val output: OutputIdentity,
) : RememberObserver {
    var committed = false
        private set

    override fun onRemembered() {
        registrations.publish(registry, output.value)
        committed = true
    }

    override fun onForgotten() = Unit
    override fun onAbandoned() = Unit
}

private class LastRendering {
    var frame: ProjectionFrame? = null
    // A local row has a frame but no producer to follow by equality.
    var owner: ProjectionRegistration? = null
}
