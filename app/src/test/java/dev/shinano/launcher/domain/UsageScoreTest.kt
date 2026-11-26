package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageScoreTest {
    private val day = 24L * 60 * 60 * 1000
    private val t0 = 1_700_000_000_000L

    @Test fun bump_firstLaunch_isOne() {
        val e = UsageScore.bump(null, t0)
        assertEquals(1.0, e.score, 1e-9)
        assertEquals(t0, e.at)
    }

    @Test fun valueAt_halvesEvery14Days() {
        val e = UsageEntry(8.0, t0)
        assertEquals(8.0, UsageScore.valueAt(e, t0), 1e-9)
        assertEquals(4.0, UsageScore.valueAt(e, t0 + 14 * day), 1e-9)
        assertEquals(2.0, UsageScore.valueAt(e, t0 + 28 * day), 1e-9)
        assertEquals(0.0, UsageScore.valueAt(null, t0), 0.0)
    }

    @Test fun bump_decaysThenAddsOne() {
        val e = UsageScore.bump(UsageEntry(4.0, t0), t0 + 14 * day)
        assertEquals(3.0, e.score, 1e-9) // 4 × 0.5 + 1
        assertEquals(t0 + 14 * day, e.at)
    }

    @Test fun valueAt_clockGoingBackwards_doesNotGrow() {
        assertEquals(5.0, UsageScore.valueAt(UsageEntry(5.0, t0), t0 - day), 1e-9)
    }

    @Test fun recentLightUse_canBeatOldHeavyUse() {
        val old = UsageEntry(10.0, t0)
        val now = t0 + 60 * day // 10 × 0.5^(60/14) ≈ 0.51
        val fresh = UsageScore.bump(null, now)
        assertTrue(UsageScore.valueAt(fresh, now) > UsageScore.valueAt(old, now))
    }

    @Test fun snapshot_usesTheSameInstantForEveryEntry() {
        val s = UsageScore.snapshot(mapOf("a" to UsageEntry(2.0, t0), "b" to UsageEntry(1.0, t0 + 14 * day)), t0 + 14 * day)
        assertEquals(1.0, s.getValue("a"), 1e-9)
        assertEquals(1.0, s.getValue("b"), 1e-9)
    }

    @Test fun codec_roundTrips_andReadsBrokenAsEmpty() {
        val data = UsageData(
            home = mapOf("p.a" to UsageEntry(2.5, t0)),
            search = mapOf("p.b" to UsageEntry(1.0, t0 + 1)),
            lastSearch = "p.b",
        )
        assertEquals(data, UsageCodec.decode(UsageCodec.encode(data)))
        assertEquals(UsageData(), UsageCodec.decode(null))
        assertEquals(UsageData(), UsageCodec.decode(""))
        assertEquals(UsageData(), UsageCodec.decode("{not json"))
        assertTrue(UsageCodec.encode(UsageData()).contains("\"version\":1"))
    }

    @Test fun channels_areIndependent() {
        val d = UsageData().with(UsageChannel.HOME, mapOf("p" to UsageEntry(1.0, t0)))
        assertEquals(1, d.of(UsageChannel.HOME).size)
        assertTrue(d.of(UsageChannel.SEARCH).isEmpty())
    }
}
