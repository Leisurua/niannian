package org.example.niannian.feature.voice

import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PcmBufferTest {
    @Test fun `playback waits for the startup buffer then reads incoming audio normally`() {
        val buffer = PcmBuffer(16)
        val output = ByteArray(4)
        assertTrue(buffer.append(byteArrayOf(1, 2, 3, 4)))
        val firstRead = FutureTask { buffer.read(output, minimumPendingBytes = 8) }
        Thread(firstRead).apply { isDaemon = true }.start()
        try {
            assertThrows(TimeoutException::class.java) { firstRead.get(100, TimeUnit.MILLISECONDS) }
            assertTrue(buffer.append(byteArrayOf(5, 6, 7, 8)))
            assertEquals(4, firstRead.get(1, TimeUnit.SECONDS).toInt())
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), output)
            assertEquals(4, buffer.read(output))
            assertArrayEquals(byteArrayOf(5, 6, 7, 8), output)
        } finally {
            buffer.cancel()
        }
    }

    @Test fun `end of short stream releases audio below startup threshold`() {
        val buffer = PcmBuffer(16)
        val output = ByteArray(4)
        assertTrue(buffer.append(byteArrayOf(1, 2, 3, 4)))
        buffer.end()

        assertEquals(4, buffer.read(output, minimumPendingBytes = 8))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), output)
        assertEquals(-1, buffer.read(output))
    }

    @Test fun `burst of small packets is played in order through end of stream`() {
        val expected = ByteArray(1024) { it.toByte() }
        val buffer = PcmBuffer(expected.size.toLong())
        for (offset in expected.indices step 8) {
            assertTrue(buffer.append(expected.copyOfRange(offset, offset + 8)))
        }
        buffer.end()

        val first = ByteArray(256)
        val rest = ByteArray(768)
        assertEquals(first.size, buffer.read(first))
        assertEquals(rest.size, buffer.read(rest))
        assertArrayEquals(expected, first + rest)
        assertEquals(-1, buffer.read(first))
    }

    @Test fun `buffer limit follows bytes awaiting playback`() {
        val buffer = PcmBuffer(8)
        assertTrue(buffer.append(ByteArray(8)))
        assertFalse(buffer.append(ByteArray(2)))
        assertEquals(2, buffer.read(ByteArray(2)))
        assertTrue(buffer.append(ByteArray(2)))
        assertFalse(buffer.append(ByteArray(2)))
    }

    @Test fun `interrupt discards pending audio and ignores late packets`() {
        val buffer = PcmBuffer(8)
        assertTrue(buffer.append(ByteArray(8)))
        buffer.cancel()
        buffer.append(ByteArray(8))

        assertEquals(-1, buffer.read(ByteArray(8), minimumPendingBytes = 8))
    }
}
