package syzygy.sample

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NavigatorTest {
    @Test
    fun backTargetsTheVisitThatOfferedIt() {
        val navigator = Navigator("home")
        assertNull(navigator.backAction())
        navigator.push("detail")
        val old = checkNotNull(navigator.backAction())
        navigator.push("detail")
        val latest = navigator.current
        old()
        assertSame(latest, navigator.current)
        checkNotNull(navigator.backAction()).invoke()
        assertTrue(navigator.canPop)
        checkNotNull(navigator.backAction()).invoke()
        assertNull(navigator.backAction())
    }

    @Test
    fun dismissedEditCannotDismissItsReplacement() {
        var current: RenameSession? = null
        fun edit() = RenameSession({ current === it }, { current = null }).also { current = it }
        val first = edit()
        val back = checkNotNull(first.backAction())
        back()
        assertNull(current)
        val next = edit()
        assertNull(first.backAction())
        back()
        assertSame(next, current)
    }

    @Test
    fun repeatedRoutesHaveDistinctEntriesAndOnlyTheCurrentEntryCanNavigate() {
        val navigator = Navigator("home")
        val root = navigator.current
        assertFalse(navigator.canPop)
        assertFalse(navigator.pop())

        assertTrue(navigator.push("home", from = root))
        val repeated = navigator.current
        assertNotSame(root, repeated)
        assertTrue(navigator.canPop)

        assertFalse(navigator.pop(from = root))
        assertFalse(navigator.push("settings", from = root))
        assertFalse(navigator.pop(from = Navigator("home").current))
        assertSame(repeated, navigator.current)

        assertTrue(navigator.pop(from = repeated))
        assertSame(root, navigator.current)
        assertFalse(navigator.canPop)
    }
}
