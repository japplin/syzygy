package syzygy.projection

import kotlin.test.assertFailsWith
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope

// Assert inside transformTest so asynchronous targets can return its TestResult to the runner.
internal suspend fun assertTransformFails(block: CoroutineScope.() -> Unit): IllegalStateException =
    assertFailsWith<IllegalStateException> {
        coroutineScope {
            block()
            // A successful transform runs indefinitely. Stop it so the missing failure is reported.
            coroutineContext.cancelChildren()
        }
    }
