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
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.EOFException
import kotlinx.io.readByteArray
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalSsioApi::class)
class IoPipelineOpsTest {
    private suspend fun assertOutput(
        expected: ByteArray, configure: IoPipeline.() -> IoPipeline
    ) {
        val pipeline = PipelineTestSource(byteArrayOf(1, 2, 3, 4, 5)).asPipeline().configure()
        try {
            val sink = Buffer()
            val expectedCount = if (expected.isEmpty()) -1L else expected.size.toLong()
            assertEquals(expectedCount, pipeline.readAtMostTo(sink, 5))
            assertContentEquals(expected, sink.readByteArray())
        }
        finally {
            pipeline.close()
        }
    }

    @Test
    fun operationsRegisterLazilyAndReturnSamePipeline() = runTest {
        val source = PipelineTestSource()
        val pipeline = source.asPipeline()
        assertSame(pipeline, pipeline.limit(2))
        assertSame(pipeline, pipeline.drop(1))
        assertSame(pipeline, pipeline.slice(0, 1))
        assertSame(pipeline, pipeline.slice(0L..1L))
        assertTrue(source.requests.isEmpty())
        pipeline.close()
    }

    @Test
    fun limitSelectsLeadingBytes() = runTest {
        assertOutput(byteArrayOf(1, 2, 3)) { limit(3) }
    }

    @Test
    fun zeroLimitProducesNoBytes() = runTest {
        assertOutput(byteArrayOf()) { limit(0) }
    }

    @Test
    fun dropRemovesLeadingBytes() = runTest {
        assertOutput(byteArrayOf(3, 4, 5)) { drop(2) }
    }

    @Test
    fun zeroDropPreservesBytes() = runTest {
        assertOutput(byteArrayOf(1, 2, 3, 4, 5)) { drop(0) }
    }

    @Test
    fun dropWholeChunkProducesNoBytes() = runTest {
        assertOutput(byteArrayOf()) { drop(5) }
    }

    @Test
    fun sliceUsesExclusiveEnd() = runTest {
        assertOutput(byteArrayOf(2, 3, 4)) { slice(1, 4) }
    }

    @Test
    fun rangeSliceUsesLastValueAsExclusiveEnd() = runTest {
        assertOutput(byteArrayOf(2, 3, 4)) { slice(1L..4L) }
    }

    @Test
    fun emptySliceProducesNoBytes() = runTest {
        assertOutput(byteArrayOf()) { slice(2, 2) }
    }

    @Test
    fun operationsComposeInRegistrationOrder() = runTest {
        assertOutput(byteArrayOf(3, 4)) { drop(1).limit(3).slice(1, 3) }
    }

    @Test
    fun dropAppliesToEverySourceChunk() = runTest {
        val pipeline = PipelineTestSource(byteArrayOf(1, 2, 3, 4, 5, 6), chunkSize = 3).asPipeline().drop(1)
        try {
            val sink = Buffer()
            assertEquals(4L, pipeline.readAtMostTo(sink, 6))
            assertContentEquals(byteArrayOf(2, 3, 5, 6), sink.readByteArray())
        }
        finally {
            pipeline.close()
        }
    }

    @Test
    fun limitDiscardsTrailingBytesOfEveryChunk() = runTest {
        val pipeline = PipelineTestSource(byteArrayOf(1, 2, 3, 4, 5, 6), chunkSize = 3).asPipeline().limit(2)
        try {
            val sink = Buffer()
            assertEquals(4L, pipeline.readAtMostTo(sink, 6))
            assertContentEquals(byteArrayOf(1, 2, 4, 5), sink.readByteArray())
        }
        finally {
            pipeline.close()
        }
    }

    @Test
    fun insufficientInputFailsDuringReading() = runTest {
        val operations: List<IoPipeline.() -> IoPipeline> = listOf({ limit(6) }, { slice(1, 6) }, { slice(1L..6L) })
        for (operation in operations) {
            val source = PipelineTestSource(byteArrayOf(1, 2, 3, 4, 5))
            val pipeline = source.asPipeline().operation()
            assertTrue(source.requests.isEmpty())
            try {
                assertFailsWith<IllegalArgumentException> { pipeline.readAtMostTo(Buffer(), 5) }
            }
            finally {
                pipeline.close()
            }
        }
    }

    @Test
    fun dropBeyondChunkFailsDuringReading() = runTest {
        val source = PipelineTestSource(byteArrayOf(1, 2, 3, 4, 5))
        val pipeline = source.asPipeline().drop(6)
        assertTrue(source.requests.isEmpty())
        try {
            assertFailsWith<EOFException> { pipeline.readAtMostTo(Buffer(), 5) }
        }
        finally {
            pipeline.close()
        }
    }

    @Test
    fun invalidBoundsFailDuringReading() = runTest {
        val operations: List<IoPipeline.() -> IoPipeline> =
            listOf({ limit(-1) }, { drop(-1) }, { slice(-1, 2) }, { slice(3, 2) }, { slice(3L, 2L) })
        for (operation in operations) {
            val source = PipelineTestSource(byteArrayOf(1, 2, 3, 4, 5))
            val pipeline = source.asPipeline().operation()
            assertTrue(source.requests.isEmpty())
            try {
                assertFailsWith<IllegalArgumentException> { pipeline.readAtMostTo(Buffer(), 5) }
            }
            finally {
                pipeline.close()
            }
        }
    }
}