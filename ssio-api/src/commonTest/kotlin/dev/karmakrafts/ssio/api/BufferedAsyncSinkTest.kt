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

import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.bytestring.ByteString
import kotlinx.io.readByteArray
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BufferedAsyncSinkTest {
    @Test
    fun writesPrimitivesInBothByteOrders() = runTest {
        for (synchronized in listOf(false, true)) {
            val raw = RecordingAsyncSink()
            val sink = raw.buffered(synchronized = synchronized)
            sink.writeByte(0x7F)
            sink.writeShort(0x1234)
            sink.writeInt(0x12345678)
            sink.writeLong(0x0102030405060708L)
            sink.writeShortLe(0x1234)
            sink.writeIntLe(0x12345678)
            sink.writeLongLe(0x0102030405060708L)
            assertTrue(raw.events.isEmpty())
            sink.emit()
            assertContentEquals(
                byteArrayOf(
                    0x7F,
                    0x12,
                    0x34,
                    0x12,
                    0x34,
                    0x56,
                    0x78,
                    1,
                    2,
                    3,
                    4,
                    5,
                    6,
                    7,
                    8,
                    0x34,
                    0x12,
                    0x78,
                    0x56,
                    0x34,
                    0x12,
                    8,
                    7,
                    6,
                    5,
                    4,
                    3,
                    2,
                    1
                ), raw.data.readByteArray()
            )
        }
    }

    @Test
    fun writesOnlyRequestedByteArrayAndByteStringSlices() = runTest {
        for (synchronized in listOf(false, true)) {
            val raw = RecordingAsyncSink()
            val sink = raw.buffered(synchronized = synchronized)
            sink.writeByteArray(byteArrayOf(0, 1, 2, 3), 1, 3)
            sink.writeByteString(ByteString(4, 5, 6, 7), 1, 3)
            sink.writeByteArray(byteArrayOf())
            sink.writeByteString(ByteString())
            sink.emit()
            assertContentEquals(byteArrayOf(1, 2, 5, 6), raw.data.readByteArray())
        }
    }

    @Test
    fun emitsPendingBytesBeforeCrossingBufferThreshold() = runTest {
        for (synchronized in listOf(false, true)) {
            val raw = RecordingAsyncSink()
            val sink = raw.buffered(bufferSize = 4, synchronized = synchronized)
            sink.writeByteArray(byteArrayOf(1, 2, 3))
            assertTrue(raw.events.isEmpty())
            sink.writeByte(4)
            assertEquals(listOf(3L), raw.writeSizes)
            sink.flush()
            assertEquals(listOf("write", "write", "flush"), raw.events)
            assertContentEquals(byteArrayOf(1, 2, 3, 4), raw.data.readByteArray())
        }
    }

    @Test
    fun allWriteTypesEmitPendingBytesWhenThresholdIsReached() = runTest {
        val writes: List<Pair<ByteArray, suspend AsyncSink.() -> Unit>> = listOf(
            byteArrayOf(1) to { writeByte(1) },
            byteArrayOf(1, 2) to { writeShort(0x0102) },
            byteArrayOf(1, 2, 3, 4) to { writeInt(0x01020304) },
            byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8) to { writeLong(0x0102030405060708L) },
            byteArrayOf(2, 1) to { writeShortLe(0x0102) },
            byteArrayOf(4, 3, 2, 1) to { writeIntLe(0x01020304) },
            byteArrayOf(8, 7, 6, 5, 4, 3, 2, 1) to { writeLongLe(0x0102030405060708L) },
            byteArrayOf(1, 2) to { writeByteArray(byteArrayOf(1, 2)) },
            byteArrayOf(1, 2) to { writeByteString(ByteString(1, 2)) },
            byteArrayOf(1, 2) to { write(Buffer().apply { write(byteArrayOf(1, 2)) }, 2) })
        for (synchronized in listOf(false, true)) {
            for ([expected, write] in writes) {
                val raw = RecordingAsyncSink()
                val sink = raw.buffered(bufferSize = 2, synchronized = synchronized)
                sink.writeByte(99)
                sink.write()
                assertContentEquals(byteArrayOf(99), raw.data.readByteArray())
                sink.emit()
                assertContentEquals(expected, raw.data.readByteArray())
            }
        }
    }

    @Test
    fun emitsLargeWritesWithoutLosingData() = runTest {
        for (synchronized in listOf(false, true)) {
            val raw = RecordingAsyncSink()
            val sink = raw.buffered(bufferSize = 2, synchronized = synchronized)
            val bytes = ByteArray(257) { it.toByte() }
            sink.writeByteArray(bytes)
            sink.flush()
            assertContentEquals(bytes, raw.data.readByteArray())
        }
    }

    @Test
    fun consumesOnlyRequestedBytesFromBuffer() = runTest {
        for (synchronized in listOf(false, true)) {
            val raw = RecordingAsyncSink()
            val sink = raw.buffered(synchronized = synchronized)
            val input = Buffer().apply { write(byteArrayOf(1, 2, 3, 4)) }
            sink.write(input, 3)
            sink.write(input, 0)
            sink.emit()
            assertContentEquals(byteArrayOf(1, 2, 3), raw.data.readByteArray())
            assertContentEquals(byteArrayOf(4), input.readByteArray())
        }
    }

    @Test
    fun emitAndFlushDoNotRepeatPreviouslyWrittenData() = runTest {
        for (synchronized in listOf(false, true)) {
            val raw = RecordingAsyncSink()
            val sink = raw.buffered(synchronized = synchronized)
            sink.emit()
            assertTrue(raw.events.isEmpty())
            sink.writeByte(42)
            sink.emit()
            sink.emit()
            assertEquals(listOf("write"), raw.events)
            sink.flush()
            sink.flush()
            assertEquals(listOf("write", "flush", "flush"), raw.events)
            assertContentEquals(byteArrayOf(42), raw.data.readByteArray())
        }
    }

    @Test
    fun gracefulCloseWritesPendingBytesBeforeClosingDelegate() = runTest {
        for (synchronized in listOf(false, true)) {
            val raw = RecordingAsyncSink()
            val sink = raw.buffered(synchronized = synchronized)
            sink.writeByteArray(byteArrayOf(1, 2, 3))
            sink.close()
            assertContentEquals(byteArrayOf(1, 2, 3), raw.data.readByteArray())
            assertEquals("write", raw.events.first())
            assertEquals("close", raw.events.last())
            assertEquals(1, raw.events.count { it == "close" })
            assertFailsWith<IllegalStateException> { sink.close() }
            assertFailsWith<IllegalStateException> { sink.closeAbruptly() }
        }
    }

    @Test
    fun abruptCloseDiscardsPendingBytes() = runTest {
        for (synchronized in listOf(false, true)) {
            val raw = RecordingAsyncSink()
            val sink = raw.buffered(synchronized = synchronized)
            sink.writeByteArray(byteArrayOf(1, 2, 3))
            sink.closeAbruptly()
            assertEquals(listOf("closeAbruptly"), raw.events)
            assertEquals(0L, raw.data.size)
            assertFailsWith<IllegalStateException> { sink.close() }
            assertFailsWith<IllegalStateException> { sink.closeAbruptly() }
        }
    }

    @Test
    fun allWritesAndFlushesRejectClosedSinks() = runTest {
        for (synchronized in listOf(false, true)) {
            for (abrupt in listOf(false, true)) {
                val sink = RecordingAsyncSink().buffered(synchronized = synchronized)
                if (abrupt) sink.closeAbruptly() else sink.close()
                assertFailsWith<IllegalStateException> { sink.writeByte(1) }
                assertFailsWith<IllegalStateException> { sink.writeShort(1) }
                assertFailsWith<IllegalStateException> { sink.writeInt(1) }
                assertFailsWith<IllegalStateException> { sink.writeLong(1) }
                assertFailsWith<IllegalStateException> { sink.writeShortLe(1) }
                assertFailsWith<IllegalStateException> { sink.writeIntLe(1) }
                assertFailsWith<IllegalStateException> { sink.writeLongLe(1) }
                assertFailsWith<IllegalStateException> { sink.writeByteArray(byteArrayOf()) }
                assertFailsWith<IllegalStateException> { sink.writeByteString(ByteString()) }
                assertFailsWith<IllegalStateException> { sink.write(Buffer(), 0) }
                assertFailsWith<IllegalStateException> { sink.emit() }
                assertFailsWith<IllegalStateException> { sink.flush() }
            }
        }
    }

    @Test
    fun failedEmitPreservesPendingDataForRetry() = runTest {
        for (synchronized in listOf(false, true)) {
            val failure = IllegalArgumentException("write failed")
            val raw = RecordingAsyncSink().apply { writeFailure = failure }
            val sink = raw.buffered(synchronized = synchronized)
            sink.writeByte(42)
            assertSame(failure, assertFailsWith<IllegalArgumentException> { sink.flush() })
            assertTrue(raw.events.isEmpty())
            raw.writeFailure = null
            sink.flush()
            assertContentEquals(byteArrayOf(42), raw.data.readByteArray())
            assertEquals(listOf("write", "flush"), raw.events)
        }
    }

    @Test
    fun synchronizedWritesPreserveEachPrimitive() = runTest {
        val raw = RecordingAsyncSink().apply { suspendWrites = true }
        val sink = raw.buffered(bufferSize = 16, synchronized = true)
        val jobs = List(32) { value -> launch { repeat(8) { sink.writeInt(value) } } }
        jobs.joinAll()
        sink.close()
        val values = List(256) { raw.data.readInt() }
        assertEquals((0..<32).associateWith { 8 }, values.groupingBy { it }.eachCount())
        assertEquals(0L, raw.data.size)
    }
}