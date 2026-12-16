package syzygy.projection

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.time.measureTime

class ProjectionRegistrationsTest {
    private val host = ProjectionHost()
    private val entries = ProjectionRegistrations()
    private fun graph(parent: ProjectionSnapshot? = null) =
        ProjectionSnapshot(host, parent, emptyMap(), emptySet()) { AutoCloseable {} }

    private data class Model(var id: Int)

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
        entries.publish(left, value)
        assertNull(entries.publish(left, value))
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
        val other = entries.publish(second, shared.copy())
        val identity = OutputIdentity(shared)
        assertSame(child, entries.find(identity, first, null)?.registry)
        assertSame(child, entries.find(identity, null, other)?.registry)
        assertNull(entries.find(identity, second, null))
        assertFailsWith<IllegalStateException> {
            entries.find(OutputIdentity(shared.copy()), null, null)
        }
        entries.remove(child)
        assertSame(first, entries.find(identity, null, null)?.registry)
    }

    @Test
    fun aHeldNestedValueFollowsItsLiveProducerBeforeConsideringLocalOrEqualValues() {
        val parent = graph()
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
