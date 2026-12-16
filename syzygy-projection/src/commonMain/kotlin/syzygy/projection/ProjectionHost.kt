package syzygy.projection

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ControlledComposition
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.currentRecomposeScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
    private val pending = mutableStateMapOf<ControlledComposition, Changes>()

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
            ProjectionSnapshot(
                this, parent, graph.projections, graph.projectionTransitions, retainGraph,
                back = (graph as? BackAlignment)?.let(::AlignedBack),
            )
        }
        return withCompositionLocal(LocalPresentation provides registry) {
            val result = content()
            register(registry, result)
            registry.back?.Publish(result)
            presentationPass = Snapshot.current.snapshotId
            result
        }
    }

    @Composable
    @NonSkippableComposable
    private fun register(registry: ProjectionSnapshot, result: Any?) {
        if (result == null || !registry.supports(result::class)) return

        val composition = currentComposer.composition
        val scope = rememberCoroutineScope()
        DisposableEffect(this, composition, registry) {
            onDispose {
                val changes = pending[composition]
                if (changes == null) {
                    // A removal-only pass has no incoming publication to commit it.
                    registrations.remove(registry)
                } else {
                    // Forget callbacks precede remember callbacks. A concurrent reader of
                    // the old assignment must still be able to take a hold until commit.
                    changes.remove(registry, registry.reference(scope))
                }
            }
        }
        val output = OutputIdentity(result)
        val publication = remember(this, composition, registry, output) {
            val changes = Snapshot.withoutReadObservation {
                pending.getOrPut(composition) { Changes(composition) }
            }
            Publication(changes, registry, output)
        }
        // Report a conflict after Compose has installed all the disposal callbacks.
        if (publication.waiting) SideEffect { publication.failure?.let { throw it } }
    }

    private inner class Changes(private val composition: ControlledComposition) {
        private val outputs = mutableMapOf<ProjectionSnapshot, OutputIdentity?>()
        private val holds = mutableListOf<ProjectionReference>()
        private var remaining = 0

        fun reserve() {
            remaining++
        }

        fun remove(registry: ProjectionSnapshot, hold: ProjectionReference) {
            outputs[registry] = null
            holds += hold
        }

        // One reservation per new remember slot. Commit before any user SideEffect
        // can observe an incomplete assignment or throw and strand the old holds.
        fun finish(registry: ProjectionSnapshot, output: OutputIdentity?): Throwable? {
            if (output != null) outputs[registry] = output
            if (--remaining != 0) return null
            if (pending[composition] === this) pending.remove(composition)
            try {
                if (outputs.isNotEmpty()) registrations.commit(outputs)
            } catch (failure: Throwable) {
                // A rejected assignment rolled back. Retired graphs still have to leave.
                for ((owner, value) in outputs) if (value == null) registrations.remove(owner)
                return failure
            } finally {
                holds.forEach { it.release() }
            }
            return null
        }
    }

    private class Publication(
        changes: Changes,
        private val registry: ProjectionSnapshot,
        private val output: OutputIdentity,
    ) : RememberObserver {
        private var batch: Changes? = changes.also { it.reserve() }
        val waiting get() = batch != null
        var failure: Throwable? = null
            private set

        override fun onRemembered() = finish(output)
        override fun onAbandoned() = finish(null)
        override fun onForgotten() = Unit

        private fun finish(value: OutputIdentity?) {
            failure = batch?.finish(registry, value)
            batch = null
        }
    }

    /** Renders a returned output using the registry recorded by its alignment. */
    @Composable
    fun Project(output: Any, modifier: Modifier = Modifier) = ProjectOutput(output, modifier, this)

    @Composable
    internal fun resolve(output: Any, parent: ProjectionSnapshot?): ProjectionFrame? {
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
            owner != null -> {
                if (!retainTarget(owner.registry)) return previous
                remember(owner) { ProjectionFrame(owner.output.value, owner.registry) }
            }
            // The child may have left while the same instance is now a local row.
            parent != null && parent.supports(output::class) ->
                remember(parent, identity) { ProjectionFrame(output, parent, local = true) }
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

    // A target needs a hold before its transition runs or its movable content is
    // scheduled. Local rows already have their enclosing rendering's hold.
    @Composable
    private fun retainTarget(registry: ProjectionSnapshot): Boolean {
        val scope = rememberCoroutineScope()
        val hold = remember(registry) {
            try {
                registry.reference(scope)
            } catch (failure: IllegalStateException) {
                // A concurrent presenter may have retired the owner after our snapshot
                // was taken. Never swallow a retention failure for a live registration.
                if (Snapshot.global { registrations.contains(registry) }) throw failure
                null
            }
        }
        if (hold != null) return true
        val retry = currentRecomposeScope
        SideEffect { retry.invalidate() }
        return false
    }
}

private class LastRendering {
    var frame: ProjectionFrame? = null
    // A local row has a frame but no producer to follow by equality.
    var owner: ProjectionRegistration? = null
}
