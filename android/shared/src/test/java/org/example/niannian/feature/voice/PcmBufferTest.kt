package org.example.niannian.feature.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PcmBufferTest {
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

        assertEquals(-1, buffer.read(ByteArray(8)))
    }
}
