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
import kotlinx.io.readByteArray
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AsyncEncodingTest {
    private fun source(bytes: ByteArray): AsyncSource = RecordingAsyncSource(bytes).buffered()

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    private suspend fun <T> assertEncoding(
        expected: T, encoded: ByteArray, writer: suspend AsyncSink.(T) -> Unit, reader: suspend AsyncSource.() -> T
    ) {
        val rawSink = RecordingAsyncSink()
        val sink = rawSink.buffered()
        sink.writer(expected)
        sink.flush()
        assertContentEquals(encoded, rawSink.data.readByteArray())
        val source = source(encoded)
        assertEquals(expected, source.reader())
        assertContentEquals(byteArrayOf(), source.readByteArray())
    }

    @Test
    fun unsignedBigEndianUsesExpectedBytes() = runTest {
        assertEncoding(0xFEu.toUByte(), bytes(0xFE), { writeUByte(it) }, { readUByte() })
        assertEncoding(0xFEDCu.toUShort(), bytes(0xFE, 0xDC), { writeUShort(it) }, { readUShort() })
        assertEncoding(0xFEDCBA98u, bytes(0xFE, 0xDC, 0xBA, 0x98), { writeUInt(it) }, { readUInt() })
        assertEncoding(
            0xFEDCBA9876543210uL,
            bytes(0xFE, 0xDC, 0xBA, 0x98, 0x76, 0x54, 0x32, 0x10),
            { writeULong(it) },
            { readULong() })
    }

    @Test
    fun unsignedLittleEndianUsesExpectedBytes() = runTest {
        assertEncoding(0xFEDCu.toUShort(), bytes(0xDC, 0xFE), { writeUShortLe(it) }, { readUShortLe() })
        assertEncoding(0xFEDCBA98u, bytes(0x98, 0xBA, 0xDC, 0xFE), { writeUIntLe(it) }, { readUIntLe() })
        assertEncoding(
            0xFEDCBA9876543210uL,
            bytes(0x10, 0x32, 0x54, 0x76, 0x98, 0xBA, 0xDC, 0xFE),
            { writeULongLe(it) },
            { readULongLe() })
    }

    @Test
    fun floatingPointUsesExpectedBytesInBothByteOrders() = runTest {
        val floats = listOf(
            -13.25F to bytes(0xC1, 0x54, 0, 0),
            0.0F to bytes(0, 0, 0, 0),
            -0.0F to bytes(0x80, 0, 0, 0),
            Float.POSITIVE_INFINITY to bytes(0x7F, 0x80, 0, 0),
            Float.NEGATIVE_INFINITY to bytes(0xFF, 0x80, 0, 0),
            Float.NaN to bytes(0x7F, 0xC0, 0, 0)
        )
        for ([value, encoded] in floats) {
            assertEncoding(value.toBits(), encoded, { writeFloat(Float.fromBits(it)) }, { readFloat().toBits() })
            assertEncoding(
                value.toBits(),
                encoded.reversedArray(),
                { writeFloatLe(Float.fromBits(it)) },
                { readFloatLe().toBits() })
        }
        val doubles = listOf(
            -13.25 to bytes(0xC0, 0x2A, 0x80, 0, 0, 0, 0, 0),
            0.0 to bytes(0, 0, 0, 0, 0, 0, 0, 0),
            -0.0 to bytes(0x80, 0, 0, 0, 0, 0, 0, 0),
            Double.POSITIVE_INFINITY to bytes(0x7F, 0xF0, 0, 0, 0, 0, 0, 0),
            Double.NEGATIVE_INFINITY to bytes(0xFF, 0xF0, 0, 0, 0, 0, 0, 0),
            Double.NaN to bytes(0x7F, 0xF8, 0, 0, 0, 0, 0, 0)
        )
        for ([value, encoded] in doubles) {
            assertEncoding(value.toBits(), encoded, { writeDouble(Double.fromBits(it)) }, { readDouble().toBits() })
            assertEncoding(
                value.toBits(),
                encoded.reversedArray(),
                { writeDoubleLe(Double.fromBits(it)) },
                { readDoubleLe().toBits() })
        }
    }

    @Test
    fun plainStringsUseUtf8WithoutPrefix() = runTest {
        assertEncoding(
            "Aé水😀",
            bytes(0x41, 0xC3, 0xA9, 0xE6, 0xB0, 0xB4, 0xF0, 0x9F, 0x98, 0x80),
            { writeString(it) },
            { readString() })
        assertEncoding("", byteArrayOf(), { writeString(it) }, { readString() })
    }

    @Test
    fun prefixedAsciiAndEmptyStringsUseExpectedBytes() = runTest {
        assertEncoding(
            "Hi!",
            bytes(0, 0, 0, 3, 0x48, 0x69, 0x21),
            { writePrefixedString(it) },
            { readPrefixedString() })
        assertEncoding(
            "Hi!",
            bytes(3, 0, 0, 0, 0x48, 0x69, 0x21),
            { writePrefixedStringLe(it) },
            { readPrefixedStringLe() })
        assertEncoding("", bytes(0, 0, 0, 0), { writePrefixedString(it) }, { readPrefixedString() })
        assertEncoding("", bytes(0, 0, 0, 0), { writePrefixedStringLe(it) }, { readPrefixedStringLe() })
    }

    @Test
    fun prefixedReadersConsumeExactlyTheEncodedByteLength() = runTest {
        val bigEndian = source(bytes(0, 0, 0, 2, 0xC3, 0xA9, 0x7F))
        assertEquals("é", bigEndian.readPrefixedString())
        assertEquals(0x7F.toByte(), bigEndian.readByte())
        val littleEndian = source(bytes(2, 0, 0, 0, 0xC3, 0xA9, 0x7F))
        assertEquals("é", littleEndian.readPrefixedStringLe())
        assertEquals(0x7F.toByte(), littleEndian.readByte())
    }

    @Test
    fun truncatedPrimitivesFail() = runTest {
        val readers: List<Pair<Int, suspend AsyncSource.() -> Any>> = listOf(
            1 to { readUByte() },
            2 to { readUShort() },
            2 to { readUShortLe() },
            4 to { readUInt() },
            4 to { readUIntLe() },
            8 to { readULong() },
            8 to { readULongLe() },
            4 to { readFloat() },
            4 to { readFloatLe() },
            8 to { readDouble() },
            8 to { readDoubleLe() })
        for ([width, reader] in readers) {
            assertFailsWith<IllegalStateException> { source(ByteArray(width - 1)).reader() }
        }
    }

    @Test
    fun truncatedPrefixedStringsFail() = runTest {
        for (prefixSize in 0..3) {
            assertFailsWith<IllegalStateException> { source(ByteArray(prefixSize)).readPrefixedString() }
            assertFailsWith<IllegalStateException> { source(ByteArray(prefixSize)).readPrefixedStringLe() }
        }
        assertFailsWith<IllegalStateException> { source(bytes(0, 0, 0, 2, 0x41)).readPrefixedString() }
        assertFailsWith<IllegalStateException> { source(bytes(2, 0, 0, 0, 0x41)).readPrefixedStringLe() }
    }
}