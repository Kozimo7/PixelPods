package com.pixelpods.app.bluetooth

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream

class AndroidL2capAapTransportTest {

    @Test
    fun readL2capFramesDeliversChunksAndExitsCleanlyOnEof() = runBlocking {
        val chunks = listOf(
            byteArrayOf(0x01, 0x00, 0x04, 0x00),
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x06, 0x00, 0x00, 0x01),
        )
        var index = 0
        val stream = object : InputStream() {
            override fun read(): Int = error("Single-byte read unused")

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (index >= chunks.size) return -1
                val next = chunks[index++]
                System.arraycopy(next, 0, b, off, next.size)
                return next.size
            }
        }

        val received = mutableListOf<ByteArray>()
        var eofCalled = false

        readL2capFrames(
            input = stream,
            shouldContinue = { true },
            onFrame = { received += it },
            onEof = { eofCalled = true },
        )

        assertTrue(eofCalled)
        assertEquals(2, received.size)
        assertArrayEquals(chunks[0], received[0])
        assertArrayEquals(chunks[1], received[1])
    }

    @Test
    fun readL2capFramesStopsWhenShouldContinueBecomesFalseWithoutCallingEof() = runBlocking {
        var reads = 0
        val stream = object : InputStream() {
            override fun read(): Int = error("Single-byte read unused")

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                reads++
                b[off] = 0x42
                return 1
            }
        }

        val received = mutableListOf<ByteArray>()
        var eofCalled = false
        var keepReading = true

        readL2capFrames(
            input = stream,
            shouldContinue = { keepReading },
            onFrame = {
                received += it
                keepReading = false
            },
            onEof = { eofCalled = true },
        )

        assertFalse(eofCalled)
        assertEquals(1, reads)
        assertEquals(1, received.size)
        assertArrayEquals(byteArrayOf(0x42), received[0])
    }
}
