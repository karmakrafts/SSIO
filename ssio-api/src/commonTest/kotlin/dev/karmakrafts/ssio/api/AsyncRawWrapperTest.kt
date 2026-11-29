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

import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.RawSink
import kotlinx.io.RawSource
import kotlinx.io.readByteArray
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AsyncRawWrapperTest {
    private class Sink : RawSink {
        val data: Buffer = Buffer()
        val requests: MutableList<Long> = ArrayList()
        var flushCount: Int = 0
        var closeCount: Int = 0
        var failure: Throwable? = null

        override fun write(source: Buffer, byteCount: Long) {
            failure?.let { throw it }
            requests += byteCount
            data.write(source, byteCount)
        }

        override fun flush() {
            failure?.let { throw it }
            flushCount++
        }

        override fun close() {
            closeCount++
        }
    }

    private class Source(bytes: ByteArray, private val maxRead: Long = Long.MAX_VALUE) : RawSource {
        val data: Buffer = Buffer().apply { write(bytes) }
        val requests: MutableList<Long> = ArrayList()
        var closeCount: Int = 0
        var failure: Throwable? = null

        override fun readAtMostTo(sink: Buffer, byteCount: Long): Long {
            failure?.let { throw it }
            requests += byteCount
            return data.readAtMostTo(sink, minOf(byteCount, maxRead))
        }

        override fun close() {
            closeCount++
        }
    }

    @Test
    fun sinkSplitsWritesIntoConfiguredChunksAndPreservesRemainder() = runTest {
        val raw = Sink()
        val sink = raw.asAsync(chunkSize = 3)
        val input = Buffer().apply { write(ByteArray(10) { it.toByte() }) }
        sink.write(input, 8)
        assertEquals(listOf(3L, 3L, 2L), raw.requests)
        assertContentEquals(ByteArray(8) { it.toByte() }, raw.data.readByteArray())
        assertContentEquals(byteArrayOf(8, 9), input.readByteArray())
    }

    @Test
    fun sinkUsesDefaultChunkSize() = runTest {
        val raw = Sink()
        val input = Buffer().apply { write(ByteArray(129)) }
        raw.asAsync().write(input, 129)
        assertEquals(listOf(64L, 64L, 1L), raw.requests)
        assertEquals(0L, input.size)
        assertEquals(129L, raw.data.size)
    }

    @Test
    fun zeroByteOperationsDoNotCallDelegates() = runTest {
        val rawSink = Sink()
        rawSink.asAsync().write(Buffer(), 0)
        assertTrue(rawSink.requests.isEmpty())
        val rawSource = Source(byteArrayOf(1))
        val output = Buffer()
        assertEquals(0L, rawSource.asAsync().readAtMostTo(output, 0))
        assertTrue(rawSource.requests.isEmpty())
        assertEquals(0L, output.size)
        assertEquals(1L, rawSource.data.size)
    }

    @Test
    fun sinkDelegatesFlushAndEitherCloseModeExactlyOnce() = runTest {
        for (abrupt in listOf(false, true)) {
            val raw = Sink()
            val sink = raw.asAsync()
            sink.flush()
            assertEquals(1, raw.flushCount)
            if (abrupt) sink.closeAbruptly() else sink.close()
            assertEquals(1, raw.closeCount)
            assertFailsWith<IllegalStateException> { sink.write(Buffer(), 0) }
            assertFailsWith<IllegalStateException> { sink.flush() }
            assertFailsWith<IllegalStateException> { sink.close() }
            assertFailsWith<IllegalStateException> { sink.closeAbruptly() }
            assertEquals(1, raw.closeCount)
        }
    }

    @Test
    fun sinkPropagatesWriteAndFlushFailures() = runTest {
        val failure = IllegalArgumentException("sink failed")
        val raw = Sink().apply { this.failure = failure }
        val sink = raw.asAsync()
        val input = Buffer().apply { writeByte(1) }
        assertPropagatedFailure(failure, assertFailsWith<IllegalArgumentException> { sink.write(input, 1) })
        assertEquals(1L, input.size)
        assertPropagatedFailure(failure, assertFailsWith<IllegalArgumentException> { sink.flush() })
    }

    @Test
    fun sourceSplitsReadsIntoConfiguredChunksAndPreservesRemainder() = runTest {
        val raw = Source(ByteArray(10) { it.toByte() })
        val source = raw.asAsync(chunkSize = 3)
        val output = Buffer().apply { writeByte(42) }
        assertEquals(8L, source.readAtMostTo(output, 8))
        assertEquals(listOf(3L, 3L, 2L), raw.requests)
        assertContentEquals(byteArrayOf(42, 0, 1, 2, 3, 4, 5, 6, 7), output.readByteArray())
        assertContentEquals(byteArrayOf(8, 9), raw.data.readByteArray())
    }

    @Test
    fun sourceAccumulatesShortReadsUntilRequestedCount() = runTest {
        val raw = Source(byteArrayOf(1, 2, 3, 4, 5), maxRead = 1)
        val output = Buffer()
        assertEquals(5L, raw.asAsync(chunkSize = 3).readAtMostTo(output, 5))
        assertEquals(listOf(3L, 3L, 3L, 2L, 1L), raw.requests)
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), output.readByteArray())
    }

    @Test
    fun sourceReturnsBytesReadBeforeEndOfStream() = runTest {
        val output = Buffer()
        val source = Source(byteArrayOf(1, 2)).asAsync(chunkSize = 3)
        assertEquals(2L, source.readAtMostTo(output, 10))
        assertContentEquals(byteArrayOf(1, 2), output.readByteArray())
        assertEquals(-1L, source.readAtMostTo(output, 10))
    }

    @Test
    fun sourceReportsEndOfStreamOnlyForNonzeroRequests() = runTest {
        val source = Source(byteArrayOf()).asAsync()
        val output = Buffer()
        assertEquals(0L, source.readAtMostTo(output, 0))
        assertEquals(-1L, source.readAtMostTo(output, 1))
        assertEquals(-1L, source.readAtMostTo(output, 1))
        assertEquals(0L, output.size)
    }

    @Test
    fun sourceDelegatesEitherCloseModeExactlyOnce() = runTest {
        for (abrupt in listOf(false, true)) {
            val raw = Source(byteArrayOf(1))
            val source = raw.asAsync()
            if (abrupt) source.closeAbruptly() else source.close()
            assertEquals(1, raw.closeCount)
            assertFailsWith<IllegalStateException> { source.readAtMostTo(Buffer(), 1) }
            assertFailsWith<IllegalStateException> { source.close() }
            assertFailsWith<IllegalStateException> { source.closeAbruptly() }
            assertEquals(1, raw.closeCount)
        }
    }

    @Test
    fun sourcePropagatesReadFailures() = runTest {
        val failure = IllegalArgumentException("source failed")
        val source = Source(byteArrayOf()).apply { this.failure = failure }.asAsync()
        val output = Buffer()
        assertPropagatedFailure(failure, assertFailsWith<IllegalArgumentException> { source.readAtMostTo(output, 1) })
        assertEquals(0L, output.size)
    }
}