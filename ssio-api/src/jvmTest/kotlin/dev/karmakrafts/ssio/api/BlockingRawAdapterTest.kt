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

import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class BlockingRawAdapterTest {
    @Test
    fun sourceForwardsBufferAndCountAndPreservesExistingBytes() {
        val delegate = JvmTestAsyncSource(byteArrayOf(1, 2, 3))
        val source = delegate.asBlocking()
        val destination = Buffer().apply { writeByte(9) }

        assertEquals(2L, source.readAtMostTo(destination, 2L))

        assertSame(destination, delegate.lastSink)
        assertEquals(listOf(2L), delegate.requests)
        assertContentEquals(byteArrayOf(9, 1, 2), destination.readByteArray())
        assertContentEquals(byteArrayOf(3), delegate.data.readByteArray())
    }

    @Test
    fun sourceForwardsZeroCountShortReadAndEndOfStream() {
        val delegate = JvmTestAsyncSource(byteArrayOf(7))
        val source = delegate.asBlocking()
        val destination = Buffer()

        assertEquals(0L, source.readAtMostTo(destination, 0L))
        assertEquals(1L, source.readAtMostTo(destination, 8L))
        assertEquals(-1L, source.readAtMostTo(destination, 8L))
        assertEquals(listOf(0L, 8L, 8L), delegate.requests)
        assertContentEquals(byteArrayOf(7), destination.readByteArray())
    }

    @Test
    fun sourcePropagatesReadFailure() {
        val failure = IOException("read")
        val delegate = JvmTestAsyncSource().apply { readFailure = failure }

        assertPropagatedFailure(failure, assertFailsWith<IOException> {
            delegate.asBlocking().readAtMostTo(Buffer(), 1L)
        })
    }

    @Test
    fun sourcePropagatesInvalidCountWithoutConsumingBytes() {
        val delegate = JvmTestAsyncSource(byteArrayOf(1))
        val destination = Buffer()

        assertFailsWith<IllegalArgumentException> {
            delegate.asBlocking().readAtMostTo(destination, -1L)
        }

        assertEquals(listOf(-1L), delegate.requests)
        assertEquals(0L, destination.size)
        assertContentEquals(byteArrayOf(1), delegate.data.readByteArray())
    }

    @Test
    fun sourceCloseWaitsForGracefulDelegateClose() {
        val delegate = JvmTestAsyncSource()

        delegate.asBlocking().close()

        assertEquals(1, delegate.closeCount)
        assertEquals(0, delegate.abruptCloseCount)
    }

    @Test
    fun sourcePropagatesCloseFailure() {
        val failure = IOException("close")
        val delegate = JvmTestAsyncSource().apply { closeFailure = failure }

        assertPropagatedFailure(failure, assertFailsWith<IOException> { delegate.asBlocking().close() })
        assertEquals(1, delegate.closeCount)
        assertEquals(0, delegate.abruptCloseCount)
    }

    @Test
    fun sinkForwardsBufferAndCountWithoutConsumingRemainingBytes() {
        val delegate = JvmTestAsyncSink()
        val sink = delegate.asBlocking()
        val source = Buffer().apply { write(byteArrayOf(1, 2, 3)) }

        sink.write(source, 2L)

        assertSame(source, delegate.lastSource)
        assertEquals(listOf(2L), delegate.requests)
        assertContentEquals(byteArrayOf(1, 2), delegate.data.readByteArray())
        assertContentEquals(byteArrayOf(3), source.readByteArray())
    }

    @Test
    fun sinkForwardsZeroWriteFlushAndGracefulCloseInOrder() {
        val delegate = JvmTestAsyncSink()
        val sink = delegate.asBlocking()
        val source = Buffer().apply { writeByte(7) }

        sink.write(source, 0L)
        sink.flush()
        sink.close()

        assertEquals(listOf(0L), delegate.requests)
        assertEquals(listOf("write", "flush", "close"), delegate.events)
        assertEquals(0, delegate.abruptCloseCount)
        assertEquals(0L, delegate.data.size)
        assertContentEquals(byteArrayOf(7), source.readByteArray())
    }

    @Test
    fun sinkPropagatesWriteFlushAndCloseFailures() {
        val writeFailure = IOException("write")
        val flushFailure = IOException("flush")
        val closeFailure = IOException("close")
        val delegate = JvmTestAsyncSink().apply {
            this.writeFailure = writeFailure
            this.flushFailure = flushFailure
            this.closeFailure = closeFailure
        }
        val sink = delegate.asBlocking()
        val source = Buffer().apply { writeByte(7) }

        assertPropagatedFailure(writeFailure, assertFailsWith<IOException> { sink.write(source, 1L) })
        assertPropagatedFailure(flushFailure, assertFailsWith<IOException> { sink.flush() })
        assertPropagatedFailure(closeFailure, assertFailsWith<IOException> { sink.close() })
        assertEquals(1L, source.size)
        assertEquals(listOf("write", "flush", "close"), delegate.events)
    }

    @Test
    fun sinkPropagatesInvalidCountWithoutConsumingBytes() {
        val delegate = JvmTestAsyncSink()
        val source = Buffer().apply { writeByte(1) }

        assertFailsWith<IllegalArgumentException> {
            delegate.asBlocking().write(source, -1L)
        }

        assertEquals(listOf(-1L), delegate.requests)
        assertEquals(0L, delegate.data.size)
        assertContentEquals(byteArrayOf(1), source.readByteArray())
    }
}