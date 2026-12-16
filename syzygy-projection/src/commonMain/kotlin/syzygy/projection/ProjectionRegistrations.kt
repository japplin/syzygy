package syzygy.projection

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot

/** The hash must stay stable even if a model's contents change after registration. */
internal expect fun outputIdentityHash(value: Any): Int

internal class OutputIdentity(val value: Any) {
    override fun equals(other: Any?): Boolean = other is OutputIdentity && value === other.value
    override fun hashCode(): Int = outputIdentityHash(value)
}

internal class ProjectionRegistration(val registry: ProjectionSnapshot, val output: OutputIdentity)

/** One output per producer. A forwarded output can have several producers along its path. */
internal class ProjectionRegistrations {
    private val byRegistry = mutableStateMapOf<ProjectionSnapshot, ProjectionRegistration>()
    private val byOutput = mutableStateMapOf<OutputIdentity, List<ProjectionRegistration>>()
    private var replacements by mutableStateOf(replacementIndex())

    // Never expose a partially applied swap. Validation runs against the final indexes
    // inside the same snapshot, so a failed update leaves the last valid set intact.
    fun commit(changes: Map<ProjectionSnapshot, OutputIdentity?>) {
        Snapshot.withMutableSnapshot {
            for ((registry, output) in changes) {
                if (output == null) unregister(registry) else put(registry, output)
            }
            for (registry in changes.keys) validate(registry)
            replacements = replacementIndex()
        }
    }

    private fun put(registry: ProjectionSnapshot, output: OutputIdentity) {
        val old = byRegistry[registry]
        if (old?.output == output) return
        if (old != null) unindex(old)
        val registration = ProjectionRegistration(registry, output)
        byRegistry[registry] = registration
        val owners = byOutput[output]
        byOutput[output] = if (owners == null) listOf(registration) else owners + registration
    }

    fun remove(registry: ProjectionSnapshot) = Snapshot.withMutableSnapshot {
        unregister(registry)
        replacements = replacementIndex()
    }

    private fun unregister(registry: ProjectionSnapshot) {
        byRegistry.remove(registry)?.let(::unindex)
    }

    private fun unindex(registration: ProjectionRegistration) {
        val output = registration.output
        val owners = byOutput.getValue(output)
        if (owners.size == 1) byOutput.remove(output) else byOutput[output] = owners - registration
    }

    private fun validate(registry: ProjectionSnapshot) {
        val registration = byRegistry[registry] ?: return
        val output = registration.output
        val owners = byOutput.getValue(output)
        check(owners.none { it !== registration && it.registry.parent === registry.parent }) {
            "Ambiguous projection ownership for ${output.value::class.simpleName}. " +
                "Two sibling Syzygies returned the same state instance. Return a distinct instance from each sibling."
        }
    }

    fun contains(registry: ProjectionSnapshot): Boolean = registry in byRegistry

    fun find(
        output: OutputIdentity,
        parent: ProjectionSnapshot?,
        previous: ProjectionRegistration?,
    ): ProjectionRegistration? {
        exact(output, parent)?.let { return it }
        // A typed property can rebox a value class. Only search descendants by
        // equality on first render if the parent cannot render the value locally.
        if (parent != null && previous == null &&
            (parent.supports(output.value::class) || output in byOutput)
        ) return null
        if (previous != null && (parent == null || previous.registry.includes(parent))) {
            val current = byRegistry[previous.registry]
            // A live producer may already be ahead of a UI holding an older frame. An
            // equal sibling cannot take that frame just because the producer moved on.
            if (current != null) {
                if (!current.matches(output)) return previous
                return exact(current.output, previous.registry)
            }
        }

        // Resolve an equal replacement or a reboxed child within the rendering branch.
        val candidates = replacements?.value?.get(output.value::class)?.value
        if (candidates != null && candidates.isCurrent()) {
            val bucket = candidates.byHash[output.value.hashCode()]
            if (bucket != null) {
                replacement(bucket, output, parent)?.let { return it }
            }
            // An ordinary mutable model may have changed its hash without a snapshot write.
        }
        return replacement(byRegistry.values, output, parent)
    }

    // Build only on the slow path and hash only the requested type. A new assignment
    // drops the cache and any old graph references.
    private class Candidates(val byHash: Map<Int, List<ProjectionRegistration>>) {
        // Reading derived state can advance a private snapshot ID between siblings.
        // Use the global version as a conservative bound on the lifetime of a batch.
        private val version = Snapshot.global { Snapshot.current.snapshotId }

        fun isCurrent() = version == Snapshot.global { Snapshot.current.snapshotId }
    }

    // For small trees, scanning a few registrations avoids building two maps.
    private fun replacementIndex() = if (byRegistry.size < 8) null else derivedStateOf {
        byRegistry.values.groupBy { it.output.value::class }.mapValues { (_, entries) ->
            derivedStateOf {
                Candidates(entries.groupBy { it.output.value.hashCode() })
            }
        }
    }

    private fun replacement(
        candidates: Collection<ProjectionRegistration>,
        output: OutputIdentity,
        parent: ProjectionSnapshot?,
    ): ProjectionRegistration? {
        var replacement: OutputIdentity? = null
        for (candidate in candidates) {
            if (parent != null && !candidate.registry.includes(parent)) continue
            if (!candidate.matches(output)) continue
            if (replacement != null && candidate.output != replacement) ambiguous(output)
            replacement = candidate.output
        }
        return replacement?.let { exact(it, parent) }
    }

    // When a parent forwards its child's object, the deepest producer in that chain owns it.
    private fun exact(output: OutputIdentity, parent: ProjectionSnapshot?): ProjectionRegistration? {
        val owners = byOutput[output] ?: return null
        var match: ProjectionRegistration? = null
        for (candidate in owners) {
            if (parent != null && !candidate.registry.includes(parent)) continue
            if (match == null || candidate.registry.includes(match.registry)) match = candidate
            else if (!match.registry.includes(candidate.registry)) ambiguous(output)
        }
        return match
    }

    private fun ProjectionRegistration.matches(other: OutputIdentity): Boolean =
        output.value::class == other.value::class && output.value == other.value

    private fun ambiguous(output: OutputIdentity): Nothing = error(
        "Several alignments match the same ${output.value::class.simpleName} output. " +
            "Render it under its owning parent or include a distinguishing value in the state.",
    )
}
