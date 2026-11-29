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
import kotlinx.io.bytestring.ByteString
import kotlinx.io.readByteArray
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BufferedAsyncSourceTest {
    @Test
    fun readsPrimitivesAcrossSingleByteChunks() = runTest {
        val bytes = byteArrayOf(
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
        )
        for (synchronized in listOf(false, true)) {
            val raw = RecordingAsyncSource(bytes, chunkSize = 1)
            val source = raw.buffered(bufferSize = 3, synchronized = synchronized)
            assertEquals(0x7F.toByte(), source.readByte())
            assertEquals(0x1234.toShort(), source.readShort())
            assertEquals(0x12345678, source.readInt())
            assertEquals(0x0102030405060708L, source.readLong())
            assertEquals(0x1234.toShort(), source.readShortLe())
            assertEquals(0x12345678, source.readIntLe())
            assertEquals(0x0102030405060708L, source.readLongLe())
            assertTrue(raw.requests.all { it == 3L })
            assertFalse(source.awaitOrThrow(AwaitPredicate.available(1)))
        }
    }

    @Test
    fun readsExactByteSequencesWithoutConsumingFollowingBytes() = runTest {
        for (synchronized in listOf(false, true)) {
            val source =
                RecordingAsyncSource(byteArrayOf(1, 2, 3, 4, 5), chunkSize = 1).buffered(synchronized = synchronized)
            assertContentEquals(byteArrayOf(1, 2), source.readByteArray(2))
            assertEquals(ByteString(3, 4), source.readByteString(2))
            assertEquals(5.toByte(), source.readByte())
        }
    }

    @Test
    fun readsAllRemainingBytesAcrossChunks() = runTest {
        val bytes = ByteArray(257) { it.toByte() }
        for (synchronized in listOf(false, true)) {
            val source = RecordingAsyncSource(bytes, chunkSize = 3).buffered(synchronized = synchronized)
            assertContentEquals(bytes, source.readByteArray())
            assertContentEquals(byteArrayOf(), source.readByteArray())
            val byteStringSource = RecordingAsyncSource(bytes, chunkSize = 3).buffered(synchronized = synchronized)
            assertEquals(ByteString(*bytes), byteStringSource.readByteString())
            assertEquals(ByteString(), byteStringSource.readByteString())
        }
    }

    @Test
    fun zeroLengthReadsDoNotFetchData() = runTest {
        for (synchronized in listOf(false, true)) {
            val raw = RecordingAsyncSource(byteArrayOf(1))
            val source = raw.buffered(synchronized = synchronized)
            assertContentEquals(byteArrayOf(), source.readByteArray(0))
            assertEquals(ByteString(), source.readByteString(0))
            assertTrue(source.awaitOrThrow(AwaitPredicate.available(0)))
            assertTrue(raw.requests.isEmpty())
            assertEquals(1.toByte(), source.readByte())
        }
    }

    @Test
    fun insufficientDataDoesNotConsumeBufferedBytes() = runTest {
        for (synchronized in listOf(false, true)) {
            val source = RecordingAsyncSource(byteArrayOf(1, 2, 3)).buffered(synchronized = synchronized)
            assertFailsWith<IllegalStateException> { source.readInt() }
            assertFailsWith<IllegalStateException> { source.readByteArray(4) }
            assertFailsWith<IllegalStateException> { source.readByteString(4) }
            assertContentEquals(byteArrayOf(1, 2, 3), source.readByteArray(3))
            assertFailsWith<IllegalStateException> { source.readByte() }
        }
    }

    @Test
    fun rawReadsDrainPrefetchedDataBeforeReadingDelegate() = runTest {
        for (synchronized in listOf(false, true)) {
            val raw = RecordingAsyncSource(byteArrayOf(1, 2, 3, 4, 5))
            val source = raw.buffered(bufferSize = 4, synchronized = synchronized)
            assertTrue(source.awaitOrThrow(AwaitPredicate.available(3)))
            val requests = raw.requests.size
            val output = Buffer().apply { writeByte(9) }
            assertEquals(0L, source.readAtMostTo(output, 0))
            assertEquals(2L, source.readAtMostTo(output, 2))
            assertEquals(2L, source.readAtMostTo(output, 10))
            assertEquals(requests, raw.requests.size)
            assertEquals(1L, source.readAtMostTo(output, 10))
            assertEquals(-1L, source.readAtMostTo(output, 10))
            assertContentEquals(byteArrayOf(9, 1, 2, 3, 4, 5), output.readByteArray())
        }
    }

    @Test
    fun awaitReturnsFailuresAndAwaitOrThrowRethrowsOriginalError() = runTest {
        for (synchronized in listOf(false, true)) {
            val failure = IllegalArgumentException("read failed")
            val raw = RecordingAsyncSource().apply { readFailure = failure }
            val source = raw.buffered(synchronized = synchronized)
            assertSame(failure, source.await(AwaitPredicate.available(1)).exceptionOrNull())
            assertSame(failure, assertFailsWith<IllegalArgumentException> {
                source.awaitOrThrow(AwaitPredicate.available(1))
            })
            val predicate = AwaitPredicate { _, _ -> throw failure }
            assertSame(failure, source.await(predicate).exceptionOrNull())
        }
    }

    @Test
    fun closesDelegateExactlyOnceForEitherCloseMode() = runTest {
        for (synchronized in listOf(false, true)) {
            for (abrupt in listOf(false, true)) {
                val raw = RecordingAsyncSource(byteArrayOf(1, 2, 3))
                val source = raw.buffered(synchronized = synchronized)
                assertTrue(source.awaitOrThrow(AwaitPredicate.available(1)))
                if (abrupt) source.closeAbruptly() else source.close()
                assertEquals(if (abrupt) 0 else 1, raw.closeCount)
                assertEquals(if (abrupt) 1 else 0, raw.abruptCloseCount)
                assertFailsWith<IllegalStateException> { source.close() }
                assertFailsWith<IllegalStateException> { source.closeAbruptly() }
            }
        }
    }

    @Test
    fun allReadsRejectClosedSourcesEvenWithPrefetchedData() = runTest {
        for (synchronized in listOf(false, true)) {
            for (abrupt in listOf(false, true)) {
                val source = RecordingAsyncSource(ByteArray(32)).buffered(synchronized = synchronized)
                source.awaitOrThrow(AwaitPredicate.available(32))
                if (abrupt) source.closeAbruptly() else source.close()
                assertFailsWith<IllegalStateException> { source.await(AwaitPredicate.available(0)) }
                assertFailsWith<IllegalStateException> { source.readByte() }
                assertFailsWith<IllegalStateException> { source.readShort() }
                assertFailsWith<IllegalStateException> { source.readInt() }
                assertFailsWith<IllegalStateException> { source.readLong() }
                assertFailsWith<IllegalStateException> { source.readShortLe() }
                assertFailsWith<IllegalStateException> { source.readIntLe() }
                assertFailsWith<IllegalStateException> { source.readLongLe() }
                assertFailsWith<IllegalStateException> { source.readByteArray() }
                assertFailsWith<IllegalStateException> { source.readByteArray(0) }
                assertFailsWith<IllegalStateException> { source.readByteString() }
                assertFailsWith<IllegalStateException> { source.readByteString(0) }
                assertFailsWith<IllegalStateException> { source.readAtMostTo(Buffer(), 0) }
            }
        }
    }
}