package syzygy.projection

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotId
import kotlin.concurrent.Volatile

/** The hash must stay stable even if a model's contents change after registration. */
internal expect fun outputIdentityHash(value: Any): Int

internal class OutputIdentity(val value: Any) {
    override fun equals(other: Any?): Boolean = other is OutputIdentity && value === other.value
    override fun hashCode(): Int = outputIdentityHash(value)

    fun matches(other: OutputIdentity): Boolean =
        value === other.value || (value::class == other.value::class && value == other.value)
}

internal class ProjectionRegistration(val registry: ProjectionSnapshot, val output: OutputIdentity)

/** One output per producer. A forwarded output can have several producers along its path. */
internal class ProjectionRegistrations {
    private val byRegistry = mutableStateMapOf<ProjectionSnapshot, ProjectionRegistration>()
    private val byOutput = mutableStateMapOf<OutputIdentity, List<ProjectionRegistration>>()
    private var replacements by mutableStateOf(replacementIndex())

    fun remove(registry: ProjectionSnapshot) = commit(mapOf(registry to null))

    // Vacate all changed assignments before checking new ones so siblings can swap.
    // A conflict rolls both indexes back. Unchanged owners keep their registration.
    fun commit(changes: Map<ProjectionSnapshot, OutputIdentity?>) = Snapshot.withMutableSnapshot {
        for ((registry, output) in changes) {
            val old = byRegistry[registry] ?: continue
            if (old.output != output) unregister(old)
        }
        for ((registry, output) in changes) {
            if (output != null && registry !in byRegistry) register(registry, output)
        }
        replacements = replacementIndex()
    }

    private fun unregister(old: ProjectionRegistration) {
        byRegistry.remove(old.registry)
        val owners = byOutput.getValue(old.output)
        if (owners.size == 1) byOutput.remove(old.output) else byOutput[old.output] = owners - old
    }

    private fun register(registry: ProjectionSnapshot, output: OutputIdentity) {
        val owners = byOutput[output].orEmpty()
        check(owners.none { it.registry.parent === registry.parent }) {
            "Ambiguous projection ownership for ${output.value::class.simpleName}. " +
                "Two sibling Syzygies returned the same state instance. Return a distinct instance from each sibling."
        }
        val registration = ProjectionRegistration(registry, output)
        byRegistry[registry] = registration
        byOutput[output] = owners + registration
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
        if (previous != null && previous.registry.isInBranch(parent)) {
            val current = byRegistry[previous.registry]
            // A live producer may already be ahead of a UI holding an older frame. An
            // equal sibling cannot take that frame just because the producer moved on.
            if (current != null) {
                if (!current.output.matches(output)) return previous
                return exact(current.output, previous.registry)
            }
        }

        val byType = replacements?.value ?: return select(byRegistry.values, output, parent)
        val candidates = byType[output.value::class] ?: return null
        val bucket = candidates.bucket(output.value)
        if (bucket != null) select(bucket, output, parent)?.let { return it }
        // A plain mutable model can change its hash without a snapshot write.
        return select(candidates.entries, output, parent)
    }

    // toMap() captures the immutable assignment in O(1). Group it only on the first
    // equality lookup. For small trees a scan costs less than building the index.
    private fun replacementIndex() = if (byRegistry.size < 8) null else {
        val committed = byRegistry.toMap()
        lazy { committed.values.groupBy { it.output.value::class }.mapValues { Candidates(it.value) } }
    }

    private class Candidates(val entries: List<ProjectionRegistration>) {
        private inner class Buckets(val version: SnapshotId) {
            val byHash by derivedStateOf { entries.groupBy { it.output.value.hashCode() } }
        }

        @Volatile private var cached: Buckets? = null

        fun bucket(value: Any): List<ProjectionRegistration>? {
            // Rebuild once per global snapshot for plain mutations. Derived state also
            // tracks observable hash changes within the reader's snapshot.
            val version = Snapshot.global { Snapshot.current.snapshotId }
            val current = cached?.takeIf { it.version == version } ?: Buckets(version).also { cached = it }
            return current.byHash[value.hashCode()]
        }
    }

    fun exact(output: OutputIdentity, parent: ProjectionSnapshot?): ProjectionRegistration? =
        byOutput[output]?.let { select(it, output, parent) }

    // Only the same instance forwarded along one chain can have multiple owners.
    // Choose the deepest one, whether the request matched by identity or equality.
    private fun select(
        candidates: Collection<ProjectionRegistration>,
        output: OutputIdentity,
        parent: ProjectionSnapshot?,
    ): ProjectionRegistration? {
        var match: ProjectionRegistration? = null
        for (candidate in candidates) {
            if (!candidate.registry.isInBranch(parent)) continue
            if (!candidate.output.matches(output)) continue
            if (match != null && candidate.output != match.output) ambiguous(output)
            if (match == null || candidate.registry.isInBranch(match.registry)) match = candidate
            else if (!match.registry.isInBranch(candidate.registry)) ambiguous(output)
        }
        return match
    }

    private fun ambiguous(output: OutputIdentity): Nothing = error(
        "Several alignments match the same ${output.value::class.simpleName} output. " +
            "Render it under its owning parent or include a distinguishing value in the state.",
    )
}
