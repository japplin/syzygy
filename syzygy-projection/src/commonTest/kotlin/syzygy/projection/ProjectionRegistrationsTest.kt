package syzygy.projection

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.measureTime

class ProjectionRegistrationsTest {
    private val host = ProjectionHost()
    private val entries = ProjectionRegistrations()
    private fun graph(parent: ProjectionSnapshot? = null) =
        ProjectionSnapshot(host, parent, emptyMap(), emptySet(), retainGraph = { AutoCloseable {} })

    private data class Model(var id: Int)

    private fun ProjectionRegistrations.publish(registry: ProjectionSnapshot, value: Any): ProjectionRegistration? {
        val output = OutputIdentity(value)
        commit(mapOf(registry to output))
        return find(output, registry, null)
    }

    @Test
    fun identityWinsOverAnEqualPreviousOwnerAndSurvivesMutableHashCodes() {
        val left = graph()
        val right = graph()
        val value = Model(1)
        val identity = OutputIdentity(value)
        val original = entries.publish(left, value.copy())
        entries.publish(right, value)
        assertSame(right, entries.find(identity, null, original)?.registry)
        value.id++
        assertSame(right, entries.find(OutputIdentity(value), null, null)?.registry)
        entries.remove(right)
        assertNull(entries.find(identity, null, null))
        val renewed = entries.publish(left, value)
        assertSame(renewed, entries.publish(left, value))
        assertSame(left, entries.find(identity, null, null)?.registry)
    }

    @Test
    fun forwardingUsesTheDeepestOwnerAndRespectsTheRenderingParent() {
        val first = graph()
        val second = graph()
        val child = graph(first)
        val shared = Model(1)
        entries.publish(child, shared)
        entries.publish(first, shared)
        val copy = OutputIdentity(shared.copy())
        assertSame(child, entries.find(copy, first, null)?.registry)
        val other = entries.publish(second, shared.copy())
        val identity = OutputIdentity(shared)
        assertSame(child, entries.find(identity, first, null)?.registry)
        assertSame(child, entries.find(identity, null, other)?.registry)
        assertNull(entries.find(identity, second, null))
        assertFailsWith<IllegalStateException> {
            entries.find(copy, null, null)
        }
        // Equal but distinct instances in the same chain are not forwarding.
        entries.publish(child, shared.copy())
        assertFailsWith<IllegalStateException> { entries.find(copy, first, null) }
        entries.remove(child)
        assertSame(first, entries.find(identity, null, null)?.registry)
    }

    @Test
    fun aHeldNestedValueFollowsItsLiveProducerBeforeConsideringLocalOrEqualValues() {
        val parent = ProjectionSnapshot(
            host, null, mapOf(Model::class to lazy { error("Local projection initialized during lookup") }),
            emptySet(), retainGraph = { AutoCloseable {} },
        )
        val left = graph(parent)
        val right = graph(parent)
        val held = Model(1)
        val original = checkNotNull(entries.publish(left, held))
        val sibling = checkNotNull(entries.publish(right, held.copy()))
        entries.publish(left, Model(2))
        assertSame(original, entries.find(OutputIdentity(held), parent, original))
        entries.remove(left)
        assertSame(sibling, entries.find(OutputIdentity(held), parent, original))
        assertNull(entries.find(OutputIdentity(held), parent, null))
    }

    @Test
    fun reboxedChildRequiresAUniqueMatchUnderItsRenderingParent() {
        val parent = graph()
        val other = graph()
        val value = OutputIdentity(Model(1))
        entries.publish(graph(other), Model(1))
        assertNull(entries.find(value, parent, null))
        val child = entries.publish(graph(parent), Model(1))
        assertSame(child, entries.find(value, parent, null))
        entries.publish(graph(parent), Model(1))
        assertFailsWith<IllegalStateException> { entries.find(value, parent, null) }
    }

    @Test
    fun threeWaySwapCommitsTogetherAndConflictsRollbackBothIndexes() {
        val graphs = List(3) { graph() }
        val outputs = List(3) { OutputIdentity(Model(it)) }
        entries.commit(graphs.zip(outputs).toMap())
        val rotated = outputs.drop(1) + outputs.first()
        entries.commit(graphs.zip(rotated).toMap())
        val held = rotated.map { checkNotNull(entries.find(it, null, null)) }
        assertEquals(graphs, held.map { it.registry })

        assertFailsWith<IllegalStateException> {
            entries.commit(mapOf(graphs[0] to null, graphs[1] to rotated[2]))
        }
        for ((index, output) in rotated.withIndex()) {
            assertSame(held[index], entries.find(output, null, null))
            val equal = OutputIdentity((output.value as Model).copy())
            assertSame(held[index], entries.find(equal, null, held[index]))
        }
    }

    @Test
    fun shuffledUpdatesAndRemovalsAgreeWithTheFinalAssignment() {
        val random = Random(42)
        val owners = List(16) { graph() }
        val models = List(owners.size) { OutputIdentity(Model(it)) }
        var previous = emptyMap<ProjectionSnapshot, OutputIdentity>()
        repeat(100) {
            val count = random.nextInt(owners.size + 1)
            val next = owners.shuffled(random).take(count).zip(models.shuffled(random)).toMap()
            val changes = owners.shuffled(random).filter { previous[it] != next[it] }.associateWith { next[it] }
            entries.commit(changes)
            for (model in models) {
                val expected = next.entries.singleOrNull { it.value == model }?.key
                assertSame(expected, entries.find(model, null, null)?.registry)
                val copy = OutputIdentity((model.value as Model).copy())
                assertSame(expected, entries.find(copy, null, null)?.registry)
            }
            previous = next
        }
    }

    @Test
    fun bulkEqualReplacementsShareOneSearchIndex() {
        var comparisons = 0
        var hashes = 0
        class Value(val id: Int) {
            override fun equals(other: Any?): Boolean {
                comparisons++
                return other is Value && id == other.id
            }
            override fun hashCode(): Int {
                hashes++
                return id
            }
        }
        for (size in listOf(10, 100, 1_000)) {
            val index = ProjectionRegistrations()
            val original = List(size) { graph() to OutputIdentity(Value(it)) }
            index.commit(original.toMap())
            val held = original.map { checkNotNull(index.find(it.second, null, null)) }
            val lookups = held.map { old -> derivedStateOf { index.find(old.output, null, old) } }
            lookups.forEachIndexed { i, query -> assertSame(held[i], query.value) }
            val next = List(size) { graph() to OutputIdentity(Value(it)) }
            comparisons = 0
            hashes = 0
            index.commit(buildMap {
                for ((owner, _) in original) put(owner, null)
                putAll(next)
            })
            next.forEach { (owner, identity) -> assertSame(owner, index.find(identity, null, null)?.registry) }
            assertEquals(0, hashes)
            assertEquals(0, comparisons)
            repeat(3) { pass ->
                comparisons = 0
                hashes = 0
                Snapshot.withMutableSnapshot {
                    // Reuse the first window's queries only on the first pass. Later windows
                    // must find equal copies without a cached query or a previous owner.
                    lookups.forEachIndexed { i, query ->
                        val owner = if (pass == 0) query.value else index.find(OutputIdentity(Value(i)), null, null)
                        assertSame(next[i].first, owner?.registry)
                    }
                }
                val stats = "$size replacements, pass $pass, $comparisons equality checks and $hashes hashes"
                println(stats)
                assertTrue(comparisons <= size * 2, stats)
                assertTrue(hashes <= size * 3, stats)
            }
        }
    }

    @Test
    fun equalLookupUsesOnlyTheRequestedTypeInTheCurrentSnapshot() {
        val unrelated = object {
            override fun hashCode(): Int = error("Hashed an unrelated output")
        }
        val first = graph()
        val second = graph()
        entries.commit(buildMap {
            put(graph(), OutputIdentity(unrelated))
            repeat(10) { put(graph(), OutputIdentity(Model(it))) }
            put(first, OutputIdentity(Model(42)))
        })
        fun lookup() = entries.find(OutputIdentity(Model(42)), null, null)?.registry
        val before = Snapshot.takeSnapshot()
        try {
            entries.commit(mapOf(first to null, second to OutputIdentity(Model(42))))
            assertSame(second, lookup())
            assertSame(first, before.enter { lookup() })
            assertSame(second, lookup())
        } finally {
            before.dispose()
        }
    }

    @Test
    fun aCachedHitCannotHideANewlyEqualMutableSiblingInTheNextSnapshot() {
        val old = checkNotNull(entries.publish(graph(), Model(1)))
        entries.remove(old.registry)
        val models = List(12) { Model(it) }
        val owners = models.map { graph() }
        entries.commit(owners.zip(models.map(::OutputIdentity)).toMap())
        fun lookup() = Snapshot.withMutableSnapshot { entries.find(old.output, null, old) }
        assertSame(owners[1], lookup()?.registry)
        models[0].id = 1
        assertFailsWith<IllegalStateException> { lookup() }
    }

    @Test
    fun replacementBucketsCheckCollisionsAmbiguityAndChangingHashes() {
        class Value(initial: Int) {
            var id by mutableIntStateOf(initial)
            override fun hashCode() = id % 2
            override fun equals(other: Any?) = other is Value && id == other.id
        }
        val old = checkNotNull(entries.publish(graph(), Value(1)))
        entries.remove(old.registry)
        val models = List(12) { Value(it) }
        val owners = models.map { graph() }
        entries.commit(owners.zip(models.map(::OutputIdentity)).toMap())
        fun lookup() = entries.find(old.output, null, old)?.registry
        Snapshot.withMutableSnapshot {
            assertSame(owners[1], lookup())
            models[2].id = 1
            assertFailsWith<IllegalStateException> { lookup() }
            models[1].id = 0
            assertSame(owners[2], lookup())
        }
        entries.remove(owners[2])
        assertNull(lookup())
    }

    @Test
    fun exactLookupAtScale() {
        // Report timings for comparison, never gate tests on machine speed.
        val queries = 100_000
        for (size in listOf(10, 100, 1_000)) {
            val index = ProjectionRegistrations()
            val owners = List(size) { graph() }
            val outputs = owners.map { owner ->
                val model = object {
                    override fun equals(other: Any?): Boolean = error("Unexpected equality comparison")
                    override fun hashCode(): Int = error("Unexpected structural hash")
                }
                index.publish(owner, model)
                OutputIdentity(model)
            }
            fun lookups(count: Int): Int {
                var hits = 0
                repeat(count) { query ->
                    val i = query % size
                    if (index.find(outputs[i], null, null)?.registry === owners[i]) hits++
                }
                return hits
            }
            assertEquals(queries, lookups(queries))
            val median = List(5) {
                measureTime { assertEquals(queries, lookups(queries)) }.inWholeNanoseconds
            }.sorted()[2]
            println("$size registrations, median ${median / queries} ns per exact lookup")
        }
    }
}
