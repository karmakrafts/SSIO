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

package dev.karmakrafts.ssio.pipeline

import dev.karmakrafts.ssio.api.ExperimentalSsioApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalSsioApi::class)
class IoPipelineTest {
    @Test
    fun creationAndTransformRegistrationAreLazy() = runTest {
        val source = PipelineTestSource(byteArrayOf(1, 2, 3))
        val pipeline = source.asPipeline()
        var calls = 0
        assertSame(pipeline, pipeline.transform { input, output ->
            calls++
            input.transferTo(output)
        })
        assertTrue(source.requests.isEmpty())
        assertEquals(0, calls)
        assertEquals(0, source.closeCount)
        pipeline.close()
    }

    @Test
    fun readWithoutTransformsCopiesSourceBytes() = runTest {
        val source = PipelineTestSource(byteArrayOf(1, 2, 3))
        val pipeline = source.asPipeline()
        val sink = Buffer().apply { writeByte(9) }
        assertEquals(3L, pipeline.readAtMostTo(sink, 3))
        assertContentEquals(byteArrayOf(9, 1, 2, 3), sink.readByteArray())
        assertEquals(0, source.closeCount)
        pipeline.close()
    }

    @Test
    fun readReturnsMinusOneAtEndOfSource() = runTest {
        val pipeline = PipelineTestSource().asPipeline()
        val sink = Buffer()
        assertEquals(-1L, pipeline.readAtMostTo(sink, 10))
        assertEquals(0L, sink.size)
        pipeline.close()
    }

    @Test
    fun zeroByteReadDoesNotReadSourceOrRunTransforms() = runTest {
        val source = PipelineTestSource(byteArrayOf(1))
        val pipeline = source.asPipeline().transform { _, _ -> error("Unexpected transform") }
        val sink = Buffer().apply { writeByte(9) }
        assertEquals(0L, pipeline.readAtMostTo(sink, 0))
        assertTrue(source.requests.isEmpty())
        assertContentEquals(byteArrayOf(9), sink.readByteArray())
        pipeline.close()
    }

    @Test
    fun transformsRunInRegistrationOrder() = runTest {
        val pipeline = PipelineTestSource(byteArrayOf(1, 2, 3)).asPipeline()
        val stages = ArrayList<Int>()
        pipeline.transform { input, output ->
            stages += 1
            assertEquals(0L, output.size)
            while (input.size > 0) output.writeByte((input.readByte() + 1).toByte())
        }.transform { input, output ->
            stages += 2
            assertEquals(0L, output.size)
            while (input.size > 0) output.writeByte((input.readByte() * 2).toByte())
        }
        val sink = Buffer()
        assertEquals(3L, pipeline.readAtMostTo(sink, 3))
        assertEquals(listOf(1, 2), stages)
        assertContentEquals(byteArrayOf(4, 6, 8), sink.readByteArray())
        pipeline.close()
    }

    @Test
    fun readProcessesMultipleChunks() = runTest {
        val bytes = ByteArray(9000) { (it % 127).toByte() }
        val source = PipelineTestSource(bytes)
        val sizes = ArrayList<Long>()
        val pipeline = source.asPipeline().transform { input, output ->
            sizes += input.size
            input.transferTo(output)
        }
        val sink = Buffer()
        assertEquals(bytes.size.toLong(), pipeline.readAtMostTo(sink, bytes.size.toLong()))
        assertEquals(listOf(4096L, 4096L, 808L), sizes)
        assertEquals(sizes, source.requests)
        assertContentEquals(bytes, sink.readByteArray())
        pipeline.close()
    }

    @Test
    fun consecutiveReadsPreserveUnreadBytes() = runTest {
        val pipeline = PipelineTestSource(byteArrayOf(1, 2, 3, 4)).asPipeline().transform { input, output ->
            input.transferTo(output)
        }
        val sink = Buffer()
        assertEquals(2L, pipeline.readAtMostTo(sink, 2))
        assertEquals(2L, pipeline.readAtMostTo(sink, 2))
        assertContentEquals(byteArrayOf(1, 2, 3, 4), sink.readByteArray())
        pipeline.close()
    }

    @Test
    fun expandedOutputIsRetainedForNextRead() = runTest {
        val source = PipelineTestSource(byteArrayOf(1, 2, 3))
        val pipeline = source.asPipeline().transform { input, output ->
            while (input.size > 0) {
                val value = input.readByte()
                output.writeByte(value)
                output.writeByte(value)
            }
        }
        val sink = Buffer()
        assertEquals(3L, pipeline.readAtMostTo(sink, 3))
        assertContentEquals(byteArrayOf(1, 1, 2), sink.readByteArray())
        assertEquals(3L, pipeline.readAtMostTo(sink, 3))
        assertContentEquals(byteArrayOf(2, 3, 3), sink.readByteArray())
        assertEquals(listOf(3L), source.requests)
        assertEquals(-1L, pipeline.readAtMostTo(sink, 3))
        pipeline.close()
    }

    @Test
    fun emptyTransformedChunksDoNotEndReading() = runTest {
        val source = PipelineTestSource(byteArrayOf(1, 2, 3, 4), chunkSize = 2)
        var calls = 0
        val pipeline = source.asPipeline().transform { input, output ->
            if (++calls == 1) input.clear() else input.transferTo(output)
        }
        val sink = Buffer()
        assertEquals(2L, pipeline.readAtMostTo(sink, 4))
        assertContentEquals(byteArrayOf(3, 4), sink.readByteArray())
        assertEquals(2, calls)
        pipeline.close()
    }

    @Test
    fun negativeByteCountFailsWithoutReadingSource() = runTest {
        val source = PipelineTestSource(byteArrayOf(1))
        val pipeline = source.asPipeline()
        assertFailsWith<IllegalArgumentException> { pipeline.readAtMostTo(Buffer(), -1) }
        assertTrue(source.requests.isEmpty())
        pipeline.close()
    }

    @Test
    fun sourceFailurePropagatesWithoutClosing() = runTest {
        val failure = IllegalStateException("read failed")
        val source = PipelineTestSource().apply { readFailure = failure }
        val pipeline = source.asPipeline()
        assertSame(failure, assertFailsWith<IllegalStateException> {
            pipeline.readAtMostTo(Buffer(), 1)
        })
        assertEquals(0, source.closeCount)
        pipeline.close()
    }

    @Test
    fun transformFailureStopsLaterStages() = runTest {
        val failure = IllegalArgumentException("transform failed")
        val source = PipelineTestSource(byteArrayOf(1))
        val pipeline =
            source.asPipeline().transform { _, _ -> throw failure }.transform { _, _ -> error("Unexpected stage") }
        assertSame(failure, assertFailsWith<IllegalArgumentException> {
            pipeline.readAtMostTo(Buffer(), 1)
        })
        assertEquals(0, source.closeCount)
        pipeline.close()
    }

    @Test
    fun closeDelegatesToSource() = runTest {
        val source = PipelineTestSource()
        source.asPipeline().close()
        assertEquals(1, source.closeCount)
        assertEquals(0, source.abruptCloseCount)
    }

    @Test
    fun closeAbruptlyDelegatesToSource() {
        val source = PipelineTestSource()
        source.asPipeline().closeAbruptly()
        assertEquals(0, source.closeCount)
        assertEquals(1, source.abruptCloseCount)
    }

    @Test
    fun mapAndCloseReturnsValueWithoutReadingOrTransforming() = runTest {
        val source = PipelineTestSource(byteArrayOf(1, 2, 3))
        val pipeline = source.asPipeline().transform { _, _ -> error("Unexpected stage") }
        val result = pipeline.mapAndClose {
            assertEquals(0, source.closeCount)
            assertEquals(0L, it.size)
            42
        }
        assertEquals(42, result)
        assertTrue(source.requests.isEmpty())
        assertEquals(3L, source.data.size)
        assertEquals(1, source.closeCount)
    }

    @Test
    fun mapAndCloseClosesWhenMappingFails() = runTest {
        val failure = IllegalArgumentException("mapping failed")
        val source = PipelineTestSource()
        assertSame(failure, assertFailsWith<IllegalArgumentException> {
            source.asPipeline().mapAndClose<Unit> { throw failure }
        })
        assertEquals(1, source.closeCount)
    }

    @Test
    fun mapAndClosePropagatesCloseFailure() = runTest {
        val failure = IllegalStateException("close failed")
        val source = PipelineTestSource().apply { closeFailure = failure }
        assertFailsWith<IllegalStateException> { source.asPipeline().mapAndClose { 42 } }.also {
            assertEquals(failure.message, it.message)
        }
        assertEquals(1, source.closeCount)
    }

    @Test
    fun closeFailureTakesPrecedenceOverMappingFailure() = runTest {
        val source = PipelineTestSource().apply { closeFailure = IllegalStateException("close failed") }
        val failure = assertFailsWith<IllegalStateException> {
            source.asPipeline().mapAndClose<Unit> { throw IllegalArgumentException("mapping failed") }
        }
        assertEquals("close failed", failure.message)
        assertEquals(1, source.closeCount)
    }

    @Test
    fun mapAndCloseCompletesSuspendingCleanupAfterCancellation() = runTest {
        val source = PipelineTestSource()
        var mapped = false
        val job = launch {
            currentCoroutineContext()[Job]!!.cancel()
            assertFailsWith<CancellationException> {
                source.asPipeline().mapAndClose {
                    mapped = true
                    throw CancellationException("mapping cancelled")
                }
            }
        }
        job.join()
        assertTrue(mapped)
        assertFalse(job.isActive)
        assertEquals(1, source.closeCount)
        assertEquals(0, source.abruptCloseCount)
    }
}