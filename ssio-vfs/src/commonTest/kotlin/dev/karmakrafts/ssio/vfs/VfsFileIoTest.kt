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

package dev.karmakrafts.ssio.vfs

import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class VfsFileIoTest {
    @Test
    fun writeConsumesOnlyRequestedBytes() = runTest {
        val node = VfsFileNode("file.bin")
        val input = Buffer().apply { write(byteArrayOf(1, 2, 3)) }
        VfsFileSink(node).write(input, 2)
        assertContentEquals(byteArrayOf(3), input.readByteArray())
        node.useBuffer { assertContentEquals(byteArrayOf(1, 2), it.readByteArray()) }
    }

    @Test
    fun successiveWritesAppendBytes() = runTest {
        val node = VfsFileNode("file.bin")
        val sink = VfsFileSink(node)
        sink.write(Buffer().apply { writeByte(1) }, 1)
        sink.write(Buffer().apply { writeByte(2) }, 1)
        sink.flush()
        node.useBuffer { assertContentEquals(byteArrayOf(1, 2), it.readByteArray()) }
    }

    @Test
    fun zeroByteWritePreservesBothBuffers() = runTest {
        val node = VfsFileNode("file.bin", Buffer().apply { writeByte(9) })
        val input = Buffer().apply { writeByte(1) }
        VfsFileSink(node).write(input, 0)
        assertEquals(1L, input.size)
        node.useBuffer { assertContentEquals(byteArrayOf(9), it.readByteArray()) }
    }

    @Test
    fun negativeWriteFailsWithoutChangingBuffers() = runTest {
        val node = VfsFileNode("file.bin")
        val input = Buffer().apply { writeByte(1) }
        assertFailsWith<IllegalArgumentException> { VfsFileSink(node).write(input, -1) }
        assertEquals(1L, input.size)
        node.useBuffer { assertEquals(0L, it.size) }
    }

    @Test
    fun partialReadsAppendToSinkAndPreserveRemainingBytes() = runTest {
        val node = VfsFileNode("file.bin", Buffer().apply { write(byteArrayOf(1, 2, 3)) })
        val source = VfsFileSource(node)
        val output = Buffer().apply { writeByte(9) }
        assertEquals(2L, source.readAtMostTo(output, 2))
        node.useBuffer { assertEquals(1L, it.size) }
        assertEquals(1L, source.readAtMostTo(output, 5))
        assertContentEquals(byteArrayOf(9, 1, 2, 3), output.readByteArray())
    }

    @Test
    fun emptySourceReturnsMinusOneWithoutChangingSink() = runTest {
        val source = VfsFileSource(VfsFileNode("file.bin"))
        val output = Buffer().apply { writeByte(9) }
        assertEquals(-1L, source.readAtMostTo(output, 1))
        assertContentEquals(byteArrayOf(9), output.readByteArray())
    }

    @Test
    fun exhaustedSourceReturnsMinusOne() = runTest {
        val source = VfsFileSource(VfsFileNode("file.bin", Buffer().apply { writeByte(1) }))
        val output = Buffer()
        assertEquals(1L, source.readAtMostTo(output, 1))
        assertEquals(-1L, source.readAtMostTo(output, 1))
        assertEquals(-1L, source.readAtMostTo(output, 1))
        assertContentEquals(byteArrayOf(1), output.readByteArray())
    }

    @Test
    fun zeroByteReadPreservesBothBuffers() = runTest {
        val node = VfsFileNode("file.bin", Buffer().apply { writeByte(1) })
        val output = Buffer().apply { writeByte(9) }
        assertEquals(0L, VfsFileSource(node).readAtMostTo(output, 0))
        node.useBuffer { assertEquals(1L, it.size) }
        assertContentEquals(byteArrayOf(9), output.readByteArray())
        assertEquals(0L, VfsFileSource(VfsFileNode("empty.bin")).readAtMostTo(Buffer(), 0))
    }

    @Test
    fun negativeReadFailsWithoutChangingBuffers() = runTest {
        val node = VfsFileNode("file.bin", Buffer().apply { writeByte(1) })
        val output = Buffer()
        assertFailsWith<IllegalArgumentException> { VfsFileSource(node).readAtMostTo(output, -1) }
        assertEquals(0L, output.size)
        node.useBuffer { assertEquals(1L, it.size) }
    }

    @Test
    fun closingHandlesPreservesFileContents() = runTest {
        val node = VfsFileNode("file.bin", Buffer().apply { writeByte(1) })
        val source = VfsFileSource(node)
        val sink = VfsFileSink(node)
        source.close()
        source.closeAbruptly()
        sink.close()
        sink.closeAbruptly()
        node.useBuffer { assertContentEquals(byteArrayOf(1), it.readByteArray()) }
    }

    @Test
    fun fileClearEmptiesBackingBufferAndCanBeRepeated() = runTest {
        val node = VfsFileNode("file.bin", Buffer().apply { write(byteArrayOf(1, 2, 3)) })
        node.clear()
        node.clear()
        node.useBuffer { assertEquals(0L, it.size) }
    }
}