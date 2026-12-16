package syzygy.sample

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SampleAppLifetimeTest {
    @Test
    fun abandonedFirstCompositionCancelsPresentation() = withComposition { composition ->
        lateinit var app: SampleApp
        val failure = assertFailsWith<IllegalStateException> {
            composition.setContent {
                app = rememberSampleApp()
                error("render failed")
            }
        }
        assertEquals("render failed", failure.message)
        assertFalse(app.isActive)
    }

    @Test
    fun removingTheRootCancelsPresentation() = withComposition { composition ->
        lateinit var app: SampleApp
        composition.setContent { app = rememberSampleApp() }
        assertTrue(app.isActive)
        composition.setContent {}
        assertFalse(app.isActive)
    }

    private fun withComposition(test: (Composition) -> Unit) {
        val recomposer = Recomposer(EmptyCoroutineContext)
        val composition = Composition(NoOpApplier(), recomposer)
        try {
            test(composition)
        } finally {
            composition.dispose()
            recomposer.cancel()
        }
    }
}

private class NoOpApplier : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun onClear() = Unit
}
