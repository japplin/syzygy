package syzygy.projection

import androidx.compose.runtime.mutableStateMapOf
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

    // Publish both indexes in the presenter's snapshot without subscribing it to sibling updates.
    fun publish(registry: ProjectionSnapshot, value: Any): ProjectionRegistration? =
        Snapshot.withoutReadObservation {
            val old = byRegistry[registry]
            if (old?.output?.value === value) return@withoutReadObservation null
            if (old != null) unindex(old)
            val output = OutputIdentity(value)
            val registration = ProjectionRegistration(registry, output)
            byRegistry[registry] = registration
            val owners = byOutput[output]
            byOutput[output] = if (owners == null) listOf(registration) else owners + registration
            registration
        }

    fun remove(registry: ProjectionSnapshot) {
        byRegistry.remove(registry)?.let(::unindex)
    }

    private fun unindex(registration: ProjectionRegistration) {
        val output = registration.output
        val owners = byOutput.getValue(output)
        if (owners.size == 1) byOutput.remove(output) else byOutput[output] = owners - registration
    }

    // Check only changed outputs, after disposals. A replacement may reuse a retiring singleton.
    fun validate(registration: ProjectionRegistration) {
        val registry = registration.registry
        val output = registration.output
        if (byRegistry[registry] !== registration) return
        val owners = byOutput.getValue(output)
        check(owners.none { it !== registration && it.registry.parent === registry.parent }) {
            "Ambiguous projection ownership for ${output.value::class.simpleName}. " +
                "Two sibling Syzygies returned the same state instance. Return a distinct instance from each sibling."
        }
    }

    fun find(
        output: OutputIdentity,
        parent: ProjectionSnapshot?,
        previous: ProjectionSnapshot?,
    ): ProjectionRegistration? {
        exact(output, parent)?.let { return it }
        // A state holder can keep an older, equal instance. A previously local list row
        // must never be claimed by a different graph on equality alone.
        if (parent != null && previous == null) return null
        if (previous != null && (parent == null || previous.includes(parent))) {
            val current = byRegistry[previous]
            if (current != null && current.matches(output)) return exact(current.output, previous)
        }

        // Only a stale hosted value with no surviving producer needs an equality search.
        var replacement: OutputIdentity? = null
        for (candidate in byRegistry.values) {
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
