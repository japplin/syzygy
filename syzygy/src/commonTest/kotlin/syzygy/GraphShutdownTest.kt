package syzygy

import androidx.appstate.transform.testing.transformTest
import androidx.appstate.transform.transform
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class GraphShutdownTest {
    @Test
    fun releasingTheLastHoldClosesTheChildThenItsParentExactlyOnce() = transformTest {
        val closed = mutableListOf<String>()
        var visible by mutableStateOf(true)
        var value by mutableStateOf(1)
        lateinit var acquire: () -> AutoCloseable
        val child = object : AlignmentStrategy, AutoCloseable {
            @Composable
            override fun <Result> align(
                retainGraph: () -> AutoCloseable,
                content: @Composable () -> Result,
            ): Result {
                acquire = retainGraph
                return content()
            }

            override fun close() {
                closed += "child"
            }
        }
        val state = transform<Int?>(null, scope = backgroundScope, dispatcher = testDispatcher) {
            if (!visible) null
            else syzygy(createGraph = { AutoCloseable { closed += "parent" } }) {
                syzygy(createGraph = { child }) { value }
            }
        }

        advance()
        val original = acquire
        val first = acquire()
        value++
        advance()
        assertEquals(2, state.value)
        assertSame(original, acquire)
        val last = acquire()

        visible = false
        advance()
        first.close()
        first.close()
        assertTrue(closed.isEmpty())

        last.close()
        last.close()
        assertEquals(listOf("child", "parent"), closed)
        assertFailsWith<IllegalStateException> {
            val hold = acquire()
            throw AssertionError("A closed graph granted another hold: $hold")
        }
    }
}
