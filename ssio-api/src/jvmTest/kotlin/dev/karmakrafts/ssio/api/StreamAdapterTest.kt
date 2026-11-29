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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StreamAdapterTest {
    @Test
    fun inputStreamAsAsyncSourceHandlesPartialReadsAndEndOfStream() = runBlocking {
        val input = object : ByteArrayInputStream(byteArrayOf(1, 2, 3)) {
            var closeCount = 0

            override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
                super.read(bytes, offset, minOf(length, 1))

            override fun close() {
                closeCount++
            }
        }
        val source = input.asAsyncSource(chunkSize = 1)
        val destination = Buffer().apply { writeByte(9) }

        while (destination.size < 4L) {
            assertTrue(source.readAtMostTo(destination, 10L) > 0L)
        }
        assertEquals(-1L, source.readAtMostTo(destination, 10L))
        assertContentEquals(byteArrayOf(9, 1, 2, 3), destination.readByteArray())
        source.close()
        assertEquals(1, input.closeCount)
    }

    @Test
    fun inputStreamAsAsyncSourceTransfersMultipleChunks() = runBlocking {
        val expected = ByteArray(4099) { it.toByte() }
        val source = ByteArrayInputStream(expected).asAsyncSource(chunkSize = 1)
        val destination = Buffer()

        while (destination.size < expected.size.toLong()) {
            assertTrue(source.readAtMostTo(destination, 777L) > 0L)
        }

        assertEquals(-1L, source.readAtMostTo(destination, 1L))
        assertContentEquals(expected, destination.readByteArray())
        source.close()
    }

    @Test
    fun outputStreamAsAsyncSinkHonorsCountFlushAndClose() = runBlocking {
        val output = object : ByteArrayOutputStream() {
            var flushCount = 0
            var closeCount = 0

            override fun flush() {
                flushCount++
            }

            override fun close() {
                closeCount++
            }
        }
        val sink = output.asAsyncSink(chunkSize = 1)
        val expected = ByteArray(2051) { it.toByte() }
        val source = Buffer().apply {
            write(expected)
            writeByte(9)
        }

        sink.write(source, expected.size.toLong())
        sink.flush()

        assertContentEquals(expected, output.toByteArray())
        assertContentEquals(byteArrayOf(9), source.readByteArray())
        assertEquals(1, output.flushCount)
        sink.close()
        assertEquals(1, output.closeCount)
    }

    @Test
    fun asyncSourceAsInputStreamHandlesUnsignedBytesOffsetsAndEndOfStream() {
        val delegate = JvmTestAsyncSource(byteArrayOf(-1, -128, 1))
        val input = delegate.asInputStream()
        val destination = byteArrayOf(9, 9, 9, 9)

        assertEquals(0, input.read(destination, 1, 0))
        assertEquals(255, input.read())
        assertEquals(2, input.read(destination, 1, 2))
        assertContentEquals(byteArrayOf(9, -128, 1, 9), destination)
        assertEquals(-1, input.read())
        assertEquals(-1, input.read(destination))
        input.close()
        input.close()
        assertEquals(1, delegate.closeCount)
        assertEquals(0, delegate.abruptCloseCount)
    }

    @Test
    fun asyncSourceAsInputStreamHandlesEmptySource() {
        val delegate = JvmTestAsyncSource()
        val input = delegate.asInputStream()

        assertEquals(-1, input.read())
        input.close()
        assertEquals(1, delegate.closeCount)
    }

    @Test
    fun asyncSinkAsOutputStreamBuffersAndFlushesRequestedSlice() {
        val delegate = JvmTestAsyncSink()
        val output = delegate.asOutputStream()

        output.write(255)
        output.write(byteArrayOf(9, 1, 2, 9), 1, 2)
        output.write(byteArrayOf(9), 0, 0)
        assertEquals(0L, delegate.data.size)
        output.flush()

        assertContentEquals(byteArrayOf(-1, 1, 2), delegate.data.readByteArray())
        assertEquals("flush", delegate.events.last())
        output.close()
    }

    @Test
    fun asyncSinkAsOutputStreamCloseDrainsPendingBytesAndClosesOnce() {
        val delegate = JvmTestAsyncSink()
        val output = delegate.asOutputStream()

        output.write(byteArrayOf(1, 2, 3))
        output.close()
        output.close()

        assertContentEquals(byteArrayOf(1, 2, 3), delegate.data.readByteArray())
        assertEquals(1, delegate.events.count { it == "close" })
        assertEquals("close", delegate.events.last())
        assertEquals(0, delegate.abruptCloseCount)
    }

    @Test
    fun asyncSinkAsOutputStreamStillClosesDelegateWhenDrainingFails() {
        val failure = IOException("write")
        val delegate = JvmTestAsyncSink().apply { writeFailure = failure }
        val output = delegate.asOutputStream()
        output.write(1)

        assertPropagatedFailure(failure, assertFailsWith<IOException> { output.close() })
        assertEquals(listOf("write", "close"), delegate.events)
        assertEquals(0, delegate.abruptCloseCount)
    }

    @Test
    fun inputStreamAsAsyncSourcePropagatesReadAndCloseFailures() = runBlocking {
        val readFailure = IOException("read")
        val closeFailure = IOException("close")
        val input = object : InputStream() {
            override fun read(): Int = throw readFailure
            override fun close(): Unit = throw closeFailure
        }
        val source = input.asAsyncSource()

        assertPropagatedFailure(readFailure, assertFailsWith<IOException> {
            source.readAtMostTo(Buffer(), 1L)
        })
        assertPropagatedFailure(closeFailure, assertFailsWith<IOException> { source.close() })
    }

    @Test
    fun outputStreamAsAsyncSinkPropagatesWriteFlushAndCloseFailures() = runBlocking {
        val writeFailure = IOException("write")
        val flushFailure = IOException("flush")
        val closeFailure = IOException("close")
        val output = object : OutputStream() {
            override fun write(value: Int): Unit = throw writeFailure
            override fun flush(): Unit = throw flushFailure
            override fun close(): Unit = throw closeFailure
        }
        val sink = output.asAsyncSink()

        assertPropagatedFailure(writeFailure, assertFailsWith<IOException> {
            sink.write(Buffer().apply { writeByte(1) }, 1L)
        })
        assertPropagatedFailure(flushFailure, assertFailsWith<IOException> { sink.flush() })
        assertPropagatedFailure(closeFailure, assertFailsWith<IOException> { sink.close() })
    }

    @Test
    fun blockingStreamAdaptersPropagateDelegateFailures() {
        val failure = IOException("delegate")
        val input = JvmTestAsyncSource().apply { readFailure = failure }.asInputStream()
        assertPropagatedFailure(failure, assertFailsWith<IOException> { input.read() })
        input.close()

        val output = JvmTestAsyncSink().apply { writeFailure = failure }.asOutputStream()
        output.write(1)
        assertPropagatedFailure(failure, assertFailsWith<IOException> { output.flush() })
    }
}