package dev.shinano.launcher.domain

import dev.shinano.launcher.domain.OpenedNotifs.Active
import org.junit.Assert.assertEquals
import org.junit.Test

class OpenedNotifsTest {
    private fun n(key: String, group: String = key, summary: Boolean = false, auto: Boolean = true, clearable: Boolean = true) =
        Active(key, group, summary, auto, clearable)

    @Test fun rowTap_clearsAutoCancelOnly() {
        val active = listOf(n("a"), n("keep", auto = false), n("ongoing", clearable = false), n("b"))
        assertEquals(listOf("a", "b"), OpenedNotifs.keysToClear(active, null))
    }

    @Test fun cardTap_clearsOnlyThatOne() {
        val active = listOf(n("a", "g"), n("b", "g"), n("s", "g", summary = true))
        assertEquals(listOf("a"), OpenedNotifs.keysToClear(active, "a"))
        assertEquals(emptyList<String>(), OpenedNotifs.keysToClear(listOf(n("k", auto = false)), "k"))
    }

    @Test fun lastChild_takesItsSummaryWithIt() {
        val active = listOf(n("a", "g"), n("s", "g", summary = true), n("other", "h", summary = true))
        assertEquals(listOf("a", "s"), OpenedNotifs.keysToClear(active, "a"))
    }

    @Test fun summaryStays_whileAChildRemains() {
        val active = listOf(n("a", "g"), n("b", "g", auto = false), n("s", "g", summary = true))
        assertEquals(listOf("a"), OpenedNotifs.keysToClear(active, null))
    }
}
