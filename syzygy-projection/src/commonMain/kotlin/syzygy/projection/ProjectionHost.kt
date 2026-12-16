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
import androidx.compose.runtime.mutableStateListOf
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
            Snapshot.withoutReadObservation {
                pending.getOrPut(composition) { Changes(composition) }.reserve(registry, output)
            }
        }
        // Report a conflict after Compose has installed all the disposal callbacks.
        if (publication.waiting) SideEffect { publication.failure?.let { throw it } }
    }

    private inner class Changes(private val composition: ControlledComposition) {
        // Built during composition and published with the presenter's state. Only the
        // apply callbacks touch outputs and holds, so readers never see a partial swap.
        private val incoming = mutableStateListOf<Publication>()
        private val outputs = mutableMapOf<ProjectionSnapshot, OutputIdentity?>()
        private val holds = mutableListOf<ProjectionReference>()
        private var remaining = 0

        fun reserve(registry: ProjectionSnapshot, output: OutputIdentity): Publication {
            val publication = Publication(this, registry, output)
            incoming += publication
            remaining++
            return publication
        }

        fun mayOwn(output: OutputIdentity, parent: ProjectionSnapshot?): Boolean =
            incoming.any { it.mayOwn(output, parent) }

        fun remove(registry: ProjectionSnapshot, hold: ProjectionReference) {
            outputs[registry] = null
            holds += hold
        }

        // One reservation per new remember slot. Commit before any user SideEffect
        // can observe an incomplete assignment or throw and strand the old holds.
        fun finish(registry: ProjectionSnapshot, output: OutputIdentity?): Throwable? {
            if (output != null) outputs[registry] = output
            if (--remaining != 0) return null
            try {
                if (outputs.isNotEmpty()) registrations.commit(outputs)
            } catch (failure: Throwable) {
                // A rejected assignment rolled back. Retired graphs still have to leave.
                for ((owner, value) in outputs) if (value == null) registrations.remove(owner)
                return failure
            } finally {
                // Keep the pending marker observable until the indexes are ready.
                if (pending[composition] === this) pending.remove(composition)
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
        private var batch: Changes? = changes
        val waiting get() = batch != null
        var failure: Throwable? = null
            private set

        override fun onRemembered() = finish(output)
        override fun onAbandoned() = finish(null)
        override fun onForgotten() = Unit

        fun mayOwn(request: OutputIdentity, parent: ProjectionSnapshot?): Boolean {
            if (parent != null && !registry.includes(parent)) return false
            if (output == request) return true
            // Reboxed children can only match by equality when there's no local renderer.
            return parent?.supports(request.value::class) != true && output.matches(request)
        }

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
        val rendering = remember(this, parent) { LastRendering() }
        val previous = rendering.frame.takeIf { rendering.identity == identity }
        if (!LocalProjectionActive.current && previous != null) return previous

        // A concurrent UI can see a new output before onRemembered commits its owner.
        // Keep the current frame until then, before trying equal or local renderers.
        if (previous == null && isPublishing(identity, parent)) return rendering.frame

        // A registration change elsewhere need not recompose this rendering.
        val owner = remember(rendering, identity) {
            derivedStateOf(structuralEqualityPolicy()) {
                val previousOwner = rendering.owner.takeIf { rendering.identity == identity }
                registrations.find(identity, parent, previousOwner)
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
            rendering.identity = identity
            rendering.frame = frame
            rendering.owner = owner
        }
        return frame
    }

    private fun isPublishing(output: OutputIdentity, parent: ProjectionSnapshot?): Boolean {
        // Avoid subscribing every new rendering to unrelated presentation passes.
        if (Snapshot.withoutReadObservation { pending.isEmpty() }) return false
        // A swap can reuse an instance. Its committed owner stays valid until the swap.
        if (registrations.exact(output, parent) != null) return false
        return pending.values.any { it.mayOwn(output, parent) }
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
    var identity: OutputIdentity? = null
    var frame: ProjectionFrame? = null
    // A local row has a frame but no producer to follow by equality.
    var owner: ProjectionRegistration? = null
}
