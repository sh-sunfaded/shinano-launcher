package dev.shinano.launcher.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.FilterInputStream

class LimitedReadTest {
    private val data = ByteArray(40_000) { (it % 251).toByte() }

    @Test fun readsAll_upToTheLimit() {
        assertArrayEquals(data, LimitedRead.readAtMost(ByteArrayInputStream(data), data.size))
        assertArrayEquals(ByteArray(0), LimitedRead.readAtMost(ByteArrayInputStream(ByteArray(0)), 0))
    }

    @Test fun overTheLimit_isNull() {
        assertNull(LimitedRead.readAtMost(ByteArrayInputStream(data), data.size - 1))
    }

    @Test fun shortReads_areJoined() {
        val slow = object : FilterInputStream(ByteArrayInputStream(data)) {
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(len, 7))
        }
        assertArrayEquals(data, LimitedRead.readAtMost(slow, data.size))
    }
}
