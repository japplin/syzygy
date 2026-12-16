package syzygy.projection

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotId
import androidx.compose.runtime.withCompositionLocal
import kotlin.concurrent.Volatile

/**
 * Shares projection registrations between a presenter composition and its UI.
 * Supply the same instance to every [ProjectionRegistry] in the tree and call [Project] in the UI.
 * Simultaneously rendered siblings must return distinct instances when they own different projections.
 */
class ProjectionHost {
    // Each alignment owns at most one current output. An outgoing frame retains its own
    // rendering independently, so a new visit can reuse even a singleton output.
    private val registrations = mutableStateMapOf<ProjectionSnapshot, OutputIdentity>()

    // A sibling Project call can run after the presentation local has left scope.
    // Keep only the snapshot ID so the host never retains a composer or snapshot.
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
        if (result == null || registry.find(result::class) == null) return

        // Publish in the same snapshot as the transform result, without subscribing the
        // presenter to changes made by other branches.
        Snapshot.withoutReadObservation { registrations[registry] = OutputIdentity(result) }
        DisposableEffect(this, registry) {
            onDispose { registrations.remove(registry) }
        }
    }

    /** Renders a returned output using the registry recorded by its alignment. */
    @Composable
    fun Project(output: Any) = ProjectOutput(output, this)

    @Composable
    internal fun resolve(output: Any, parent: ProjectionSnapshot?): ProjectionFrame {
        check(presentationPass != Snapshot.current.snapshotId) { "Render projections in a separate UI composition." }
        val identity = OutputIdentity(output)
        val rendering = remember(this, parent, identity) { LastRendering() }
        val previous = rendering.frame
        if (!LocalProjectionActive.current && previous != null) return previous

        val owner = find(output, parent, allowEqual = parent == null || previous != null)
        if (owner == null) {
            if (previous != null) return previous
            // A nested value such as a list row can belong to its parent's graph directly.
            checkNotNull(parent) { "No graph registered ${output::class.simpleName} with this ProjectionHost." }
            return remember(parent, identity) { ProjectionFrame(output, parent) }
        }
        val (registry, result) = owner
        val frame = remember(registry, result) { ProjectionFrame(result.value, registry) }
        if (frame !== previous) SideEffect { rendering.frame = frame }
        return frame
    }

    private fun find(
        output: Any,
        parent: ProjectionSnapshot?,
        allowEqual: Boolean,
    ): Map.Entry<ProjectionSnapshot, OutputIdentity>? {
        val owners = registrations.asSequence().filter { (registry, _) -> parent == null || registry.includes(parent) }
        val exact = owners.filter { (_, result) -> result.value === output }.toList()
        // Structural state policies can keep the old instance when the producer switches
        // graphs. Match a replacement only for a hosted result, never an arbitrary nested row.
        val matches = if (exact.isEmpty() && allowEqual) {
            owners.filter { (_, result) -> result.value::class == output::class && result.value == output }.toList()
        } else exact
        if (matches.size <= 1) return matches.firstOrNull()

        // A parent can forward its child's result. Unrelated owners are ambiguous.
        return matches.singleOrNull { (candidate, result) ->
            matches.all { (other, value) -> result == value && candidate.includes(other) }
        } ?: error(
            "Several alignments match the same ${output::class.simpleName} output. " +
                "Return distinct state instances or include a branch ID in the state."
        )
    }
}

private class LastRendering(var frame: ProjectionFrame? = null)
