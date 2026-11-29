/*
 * Copyright 2026 Karma Krafts
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.karmakrafts.ssio.api

import kotlinx.coroutines.runBlocking
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.ReadableByteChannel
import java.nio.channels.WritableByteChannel
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ChannelAdapterTest {
    @Test
    fun readableChannelAsSourceHandlesShortReadsAndClosesDelegate() {
        val channel = TestReadableChannel(byteArrayOf(1, 2, 3, 4, 5), maxRead = 2)
        val source = channel.asSource()
        val destination = Buffer().apply { writeByte(9) }

        assertEquals(2L, source.readAtMostTo(destination, 4L))
        assertEquals(2L, source.readAtMostTo(destination, 4L))
        assertEquals(1L, source.readAtMostTo(destination, 4L))
        assertEquals(-1L, source.readAtMostTo(destination, 4L))
        assertContentEquals(byteArrayOf(9, 1, 2, 3, 4, 5), destination.readByteArray())
        source.close()
        assertFalse(channel.isOpen)
        assertEquals(1, channel.closeCount)
    }

    @Test
    fun writableChannelAsSinkHandlesPartialWritesAndPreservesRemainder() {
        val channel = TestWritableChannel(maxWrite = 2)
        val sink = channel.asSink()
        val source = Buffer().apply { write(byteArrayOf(1, 2, 3, 4, 5, 6)) }

        sink.write(source, 5L)
        sink.flush()

        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), channel.data.toByteArray())
        assertContentEquals(byteArrayOf(6), source.readByteArray())
        assertEquals(3, channel.writeCount)
        sink.close()
        assertFalse(channel.isOpen)
        assertEquals(1, channel.closeCount)
    }

    @Test
    fun readableChannelAsAsyncSourceHandlesPartialReadsAndEndOfStream() = runBlocking {
        val expected = ByteArray(33) { it.toByte() }
        val channel = TestReadableChannel(expected, maxRead = 3)
        val source = channel.asAsyncSource(chunkSize = 1)
        val destination = Buffer()

        while (destination.size < expected.size.toLong()) {
            assertTrue(source.readAtMostTo(destination, 11L) > 0L)
        }

        assertEquals(-1L, source.readAtMostTo(destination, 1L))
        assertContentEquals(expected, destination.readByteArray())
        source.close()
        assertFalse(channel.isOpen)
        assertEquals(1, channel.closeCount)
    }

    @Test
    fun writableChannelAsAsyncSinkHandlesMultipleChunksAndPartialWrites() = runBlocking {
        val channel = TestWritableChannel(maxWrite = 37)
        val sink = channel.asAsyncSink(chunkSize = 1)
        val expected = ByteArray(2051) { it.toByte() }
        val source = Buffer().apply {
            write(expected)
            writeByte(9)
        }

        sink.write(source, expected.size.toLong())
        sink.flush()

        assertContentEquals(expected, channel.data.toByteArray())
        assertContentEquals(byteArrayOf(9), source.readByteArray())
        assertTrue(channel.writeCount > 1)
        sink.close()
        assertFalse(channel.isOpen)
        assertEquals(1, channel.closeCount)
    }

    @Test
    fun asyncSourceAsChannelRespectsDirectBufferWindowAndEndOfStream() {
        val delegate = JvmTestAsyncSource(byteArrayOf(1, 2, 3))
        val channel = delegate.asByteChannel()
        val destination = ByteBuffer.allocateDirect(4)
        repeat(4) { destination.put(it, 9.toByte()) }
        destination.position(1)
        destination.limit(3)

        assertTrue(channel.isOpen)
        assertEquals(2, channel.read(destination))
        assertEquals(3, destination.position())
        assertEquals(3, destination.limit())
        destination.clear()
        assertEquals(9.toByte(), destination.get(0))
        assertEquals(1.toByte(), destination.get(1))
        assertEquals(2.toByte(), destination.get(2))
        assertEquals(9.toByte(), destination.get(3))
        assertEquals(1, channel.read(destination))
        assertEquals(3.toByte(), destination.get(0))
        destination.clear()
        assertEquals(-1, channel.read(destination))
        channel.close()
        channel.close()
        assertFalse(channel.isOpen)
        assertEquals(1, delegate.closeCount)
        assertEquals(0, delegate.abruptCloseCount)
    }

    @Test
    fun asyncSinkAsChannelConsumesReadOnlyBufferWindowAndDrainsOnClose() {
        val delegate = JvmTestAsyncSink()
        val channel = delegate.asByteChannel()
        val source = ByteBuffer.wrap(byteArrayOf(9, 1, 2, 9)).asReadOnlyBuffer()
        source.position(1)
        source.limit(3)

        assertTrue(channel.isOpen)
        assertEquals(2, channel.write(source))
        assertEquals(3, source.position())
        assertEquals(3, source.limit())
        assertEquals(0, channel.write(source))
        channel.close()
        channel.close()

        assertContentEquals(byteArrayOf(1, 2), delegate.data.readByteArray())
        assertFalse(channel.isOpen)
        assertEquals(1, delegate.events.count { it == "close" })
        assertEquals(0, delegate.abruptCloseCount)
    }

    @Test
    fun asyncSinkAsChannelHandlesDirectBuffer() {
        val delegate = JvmTestAsyncSink()
        val channel = delegate.asByteChannel()
        val source = ByteBuffer.allocateDirect(3)
        source.put(byteArrayOf(1, 2, 3))
        source.flip()

        assertEquals(3, channel.write(source))
        assertFalse(source.hasRemaining())
        channel.close()
        assertContentEquals(byteArrayOf(1, 2, 3), delegate.data.readByteArray())
    }

    @Test
    fun rawChannelAdaptersPropagateIoFailures() {
        val failure = IOException("channel")
        val readable = TestReadableChannel(byteArrayOf()).apply { readFailure = failure }
        val source = readable.asSource()
        assertSame(failure, assertFailsWith<IOException> { source.readAtMostTo(Buffer(), 1L) })
        source.close()

        val writable = TestWritableChannel().apply { writeFailure = failure }
        val sink = writable.asSink()
        assertSame(failure, assertFailsWith<IOException> {
            sink.write(Buffer().apply { writeByte(1) }, 1L)
        })
        sink.close()
    }

    @Test
    fun asyncChannelAdaptersPropagateIoFailures() = runBlocking {
        val failure = IOException("channel")
        val readable = TestReadableChannel(byteArrayOf()).apply { readFailure = failure }
        val source = readable.asAsyncSource()
        assertPropagatedFailure(failure, assertFailsWith<IOException> { source.readAtMostTo(Buffer(), 1L) })
        source.close()

        val writable = TestWritableChannel().apply { writeFailure = failure }
        val sink = writable.asAsyncSink()
        assertPropagatedFailure(failure, assertFailsWith<IOException> {
            sink.write(Buffer().apply { writeByte(1) }, 1L)
        })
        sink.close()
    }

    private class TestReadableChannel(
        private val bytes: ByteArray, private val maxRead: Int = Int.MAX_VALUE
    ) : ReadableByteChannel {
        private var position = 0
        private var open = true
        var closeCount = 0
        var readFailure: IOException? = null

        override fun isOpen(): Boolean = open

        override fun read(destination: ByteBuffer): Int {
            if (!open) throw ClosedChannelException()
            readFailure?.let { throw it }
            if (!destination.hasRemaining()) return 0
            if (position == bytes.size) return -1
            val count = minOf(destination.remaining(), bytes.size - position, maxRead)
            destination.put(bytes, position, count)
            position += count
            return count
        }

        override fun close() {
            closeCount++
            open = false
        }
    }

    private class TestWritableChannel(
        private val maxWrite: Int = Int.MAX_VALUE
    ) : WritableByteChannel {
        private var open = true
        val data = ByteArrayOutputStream()
        var writeCount = 0
        var closeCount = 0
        var writeFailure: IOException? = null

        override fun isOpen(): Boolean = open

        override fun write(source: ByteBuffer): Int {
            if (!open) throw ClosedChannelException()
            writeFailure?.let { throw it }
            val count = minOf(source.remaining(), maxWrite)
            val bytes = ByteArray(count)
            source.get(bytes)
            data.write(bytes)
            writeCount++
            return count
        }

        override fun close() {
            closeCount++
            open = false
        }
    }
}