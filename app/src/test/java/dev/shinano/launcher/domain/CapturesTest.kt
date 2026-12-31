package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class CapturesTest {
    private fun memo(text: String, n: Int = 0) = Capture(UUID(0, n.toLong()).toString(), text, 1_798_700_000_000)

    @Test fun create_trimsAndChecksTheLength() {
        assertNull(Captures.create(" \n　", 1))
        assertEquals("a\nb", Captures.create("  a\nb \n", 1)?.text)
        assertEquals(2000, Captures.create("あ".repeat(2000) + "\n", 1)?.text?.length)
        assertNull(Captures.create("あ".repeat(2001), 1))
        assertEquals(1L, Captures.create("a", 1)?.createdAt)
    }

    @Test fun create_givesEachMemoItsOwnUuid() {
        val a = Captures.create("a", 1)!!
        assertEquals(a.id, UUID.fromString(a.id).toString())
        assertNotEquals(a.id, Captures.create("a", 1)!!.id)
    }

    @Test fun encode_matchesTheServer() = assertEquals(
        """{"captures":[{"id":"00000000-0000-0000-0000-000000000000","text":"牛乳\n\"卵\"","created_at":1798700000000}]}""",
        Captures.encode(listOf(memo("牛乳\n\"卵\""))).decodeToString(),
    )

    @Test fun batches_limitTheCount_andKeepTheOrder() {
        val all = List(61) { memo("$it", it) }
        val batches = Captures.batches(all)
        assertEquals(listOf(30, 30, 1), batches.map { it.size })
        assertEquals(all, batches.flatten())
        assertTrue(Captures.batches(emptyList()).isEmpty())
    }

    /** JSON で 6 倍に伸びる文字でも、件数でなくバイト数で分ける。 */
    @Test fun batches_limitTheBytes() {
        val all = List(30) { memo("\u0001".repeat(2000), it) }
        val batches = Captures.batches(all)
        assertEquals(all, batches.flatten())
        assertEquals(2, batches.size)
        batches.forEach { assertTrue(Captures.encode(it).size <= Captures.MAX_BATCH_BYTES) }
        // 分けすぎていない: 次の 1 件を足すと、上限を超える。
        assertTrue(Captures.encode(batches[0] + batches[1][0]).size > Captures.MAX_BATCH_BYTES)
    }

    @Test fun accepted_countsOnlyWhatWasSent() {
        val sent = listOf(memo("a", 1), memo("b", 2))
        assertEquals(setOf(sent[0].id), Captures.accepted("""{"accepted":["${sent[0].id}","${UUID(0, 9)}"],"later":1}""", sent))
        assertEquals(emptySet<String>(), Captures.accepted("""{"accepted":[]}""", sent))
        assertNull(Captures.accepted("<html>", sent))
        assertNull(Captures.accepted("{}", sent))
    }

    @Test fun toString_doesNotShowTheText() = assertFalse(memo("ひみつ").toString().contains("ひみつ"))

    @Test fun settings_areOffByDefault_alsoForOldData() {
        assertFalse(Settings().museMemo)
        assertFalse(SettingsCodec.decode("""{"version":1,"settings":{"showBattery":true}}""").museMemo)
    }
}
