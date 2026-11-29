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
import kotlinx.io.EOFException
import kotlinx.io.readByteArray
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class CollectionExtensionsTest {
    private fun source(bytes: ByteArray): AsyncSource = RecordingAsyncSource(bytes).buffered()

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    private fun prefix(littleEndian: Boolean): ByteArray = if (littleEndian) bytes(2, 0, 0, 0) else bytes(0, 0, 0, 2)

    @Test
    fun syncListsUseExpectedBytesAndCallbackOrder() {
        for (littleEndian in listOf(false, true)) {
            val values = listOf(0x12345678, -2)
            val expected = prefix(littleEndian) + bytes(0x12, 0x34, 0x56, 0x78, 0xFF, 0xFF, 0xFF, 0xFE)
            val buffer = Buffer()
            val written = mutableListOf<Int>()
            if (littleEndian) buffer.writeListLe(values) {
                written += it
                writeInt(it)
            }
            else buffer.writeList(values) {
                written += it
                writeInt(it)
            }
            assertEquals(values, written)
            assertContentEquals(expected, buffer.readByteArray())
            buffer.write(expected + bytes(0x7F))
            val read = if (littleEndian) buffer.readListLe { readInt() } else buffer.readList { readInt() }
            assertEquals(values, read)
            assertEquals(0x7F.toByte(), buffer.readByte())
        }
    }

    @Test
    fun asyncListsUseExpectedBytesAndCallbackOrder() = runTest {
        for (littleEndian in listOf(false, true)) {
            val values = listOf(0x12345678, -2)
            val expected = prefix(littleEndian) + bytes(0x12, 0x34, 0x56, 0x78, 0xFF, 0xFF, 0xFF, 0xFE)
            val rawSink = RecordingAsyncSink()
            val sink = rawSink.buffered()
            val written = mutableListOf<Int>()
            if (littleEndian) sink.writeListLe(values) {
                written += it
                writeInt(it)
            }
            else sink.writeList(values) {
                written += it
                writeInt(it)
            }
            sink.flush()
            assertEquals(values, written)
            assertContentEquals(expected, rawSink.data.readByteArray())
            val source = source(expected + bytes(0x7F))
            val read = if (littleEndian) source.readListLe { readInt() } else source.readList { readInt() }
            assertEquals(values, read)
            assertEquals(0x7F.toByte(), source.readByte())
        }
    }

    @Test
    fun syncMapsUseExpectedBytesAndInterleavedCallbacks() {
        for (littleEndian in listOf(false, true)) {
            val values = linkedMapOf(0x11.toByte() to 0x12345678, 0x22.toByte() to -2)
            val expected = prefix(littleEndian) + bytes(0x11, 0x12, 0x34, 0x56, 0x78, 0x22, 0xFF, 0xFF, 0xFF, 0xFE)
            val buffer = Buffer()
            val calls = mutableListOf<String>()
            if (littleEndian) buffer.writeMapLe(values, {
                calls += "key:$it"
                writeByte(it)
            }, {
                calls += "value:$it"
                writeInt(it)
            })
            else buffer.writeMap(values, {
                calls += "key:$it"
                writeByte(it)
            }, {
                calls += "value:$it"
                writeInt(it)
            })
            assertEquals(listOf("key:17", "value:305419896", "key:34", "value:-2"), calls)
            assertContentEquals(expected, buffer.readByteArray())
            buffer.write(expected + bytes(0x7F))
            val read = if (littleEndian) buffer.readMapLe({ readByte() }, { readInt() })
            else buffer.readMap({ readByte() }, { readInt() })
            assertEquals(values, read)
            assertEquals(values.keys.toList(), read.keys.toList())
            assertEquals(0x7F.toByte(), buffer.readByte())
        }
    }

    @Test
    fun asyncMapsUseExpectedBytesAndInterleavedCallbacks() = runTest {
        for (littleEndian in listOf(false, true)) {
            val values = linkedMapOf(0x11.toByte() to 0x12345678, 0x22.toByte() to -2)
            val expected = prefix(littleEndian) + bytes(0x11, 0x12, 0x34, 0x56, 0x78, 0x22, 0xFF, 0xFF, 0xFF, 0xFE)
            val rawSink = RecordingAsyncSink()
            val sink = rawSink.buffered()
            val calls = mutableListOf<String>()
            if (littleEndian) sink.writeMapLe(values, {
                calls += "key:$it"
                writeByte(it)
            }, {
                calls += "value:$it"
                writeInt(it)
            })
            else sink.writeMap(values, {
                calls += "key:$it"
                writeByte(it)
            }, {
                calls += "value:$it"
                writeInt(it)
            })
            sink.flush()
            assertEquals(listOf("key:17", "value:305419896", "key:34", "value:-2"), calls)
            assertContentEquals(expected, rawSink.data.readByteArray())
            val source = source(expected + bytes(0x7F))
            val read = if (littleEndian) source.readMapLe({ readByte() }, { readInt() })
            else source.readMap({ readByte() }, { readInt() })
            assertEquals(values, read)
            assertEquals(values.keys.toList(), read.keys.toList())
            assertEquals(0x7F.toByte(), source.readByte())
        }
    }

    @Test
    fun syncEmptyCollectionsDoNotInvokeCallbacks() {
        val buffer = Buffer()
        buffer.writeList(emptyList<Int>()) { error("Unexpected element writer") }
        buffer.writeListLe(emptyList<Int>()) { error("Unexpected element writer") }
        buffer.writeMap(emptyMap<Int, Int>(), { error("Unexpected key writer") }, { error("Unexpected value writer") })
        buffer.writeMapLe(
            emptyMap<Int, Int>(),
            { error("Unexpected key writer") },
            { error("Unexpected value writer") })
        assertContentEquals(ByteArray(16), buffer.readByteArray())
        buffer.write(ByteArray(16))
        assertEquals(emptyList(), buffer.readList<Int> { error("Unexpected element reader") })
        assertEquals(emptyList(), buffer.readListLe<Int> { error("Unexpected element reader") })
        assertEquals(
            emptyMap(),
            buffer.readMap<Int, Int>({ error("Unexpected key reader") }, { error("Unexpected value reader") })
        )
        assertEquals(
            emptyMap(),
            buffer.readMapLe<Int, Int>({ error("Unexpected key reader") }, { error("Unexpected value reader") })
        )
        assertEquals(0L, buffer.size)
    }

    @Test
    fun asyncEmptyCollectionsDoNotInvokeCallbacks() = runTest {
        val rawSink = RecordingAsyncSink()
        val sink = rawSink.buffered()
        sink.writeList(emptyList<Int>()) { error("Unexpected element writer") }
        sink.writeListLe(emptyList<Int>()) { error("Unexpected element writer") }
        sink.writeMap(emptyMap<Int, Int>(), { error("Unexpected key writer") }, { error("Unexpected value writer") })
        sink.writeMapLe(emptyMap<Int, Int>(), { error("Unexpected key writer") }, { error("Unexpected value writer") })
        sink.flush()
        assertContentEquals(ByteArray(16), rawSink.data.readByteArray())
        val source = source(ByteArray(16))
        assertEquals(emptyList(), source.readList<Int> { error("Unexpected element reader") })
        assertEquals(emptyList(), source.readListLe<Int> { error("Unexpected element reader") })
        assertEquals(
            emptyMap(),
            source.readMap<Int, Int>({ error("Unexpected key reader") }, { error("Unexpected value reader") })
        )
        assertEquals(
            emptyMap(),
            source.readMapLe<Int, Int>({ error("Unexpected key reader") }, { error("Unexpected value reader") })
        )
        assertContentEquals(byteArrayOf(), source.readByteArray())
    }

    @Test
    fun truncatedSyncCollectionsFail() {
        for (littleEndian in listOf(false, true)) {
            for (encoded in listOf(byteArrayOf(), bytes(0, 0, 0), prefix(littleEndian) + bytes(0, 0, 0, 1))) {
                val listSource = Buffer().apply { write(encoded) }
                assertFailsWith<EOFException> {
                    if (littleEndian) listSource.readListLe { readInt() } else listSource.readList { readInt() }
                }
                val mapSource = Buffer().apply { write(encoded) }
                assertFailsWith<EOFException> {
                    if (littleEndian) mapSource.readMapLe({ readInt() }, { readInt() })
                    else mapSource.readMap({ readInt() }, { readInt() })
                }
            }
        }
    }

    @Test
    fun truncatedAsyncCollectionsFail() = runTest {
        for (littleEndian in listOf(false, true)) {
            for (encoded in listOf(byteArrayOf(), bytes(0, 0, 0), prefix(littleEndian) + bytes(0, 0, 0, 1))) {
                val listSource = source(encoded)
                assertFailsWith<IllegalStateException> {
                    if (littleEndian) listSource.readListLe { readInt() } else listSource.readList { readInt() }
                }
                val mapSource = source(encoded)
                assertFailsWith<IllegalStateException> {
                    if (littleEndian) mapSource.readMapLe({ readInt() }, { readInt() })
                    else mapSource.readMap({ readInt() }, { readInt() })
                }
            }
        }
    }

    @Test
    fun callbackErrorsPropagateUnchanged() = runTest {
        val failure = IllegalArgumentException("Callback failure")
        for (littleEndian in listOf(false, true)) {
            val buffer = Buffer().apply { write(prefix(littleEndian)) }
            assertSame(failure, assertFailsWith<IllegalArgumentException> {
                if (littleEndian) buffer.readListLe<Int> { throw failure }
                else buffer.readList<Int> { throw failure }
            })
            val source = source(prefix(littleEndian))
            assertSame(failure, assertFailsWith<IllegalArgumentException> {
                if (littleEndian) source.readMapLe({ 1 }, { throw failure })
                else source.readMap({ 1 }, { throw failure })
            })
            assertSame(failure, assertFailsWith<IllegalArgumentException> {
                if (littleEndian) buffer.writeMapLe(mapOf(1 to 2), { throw failure }, { writeInt(it) })
                else buffer.writeMap(mapOf(1 to 2), { throw failure }, { writeInt(it) })
            })
            val sink = RecordingAsyncSink().buffered()
            assertSame(failure, assertFailsWith<IllegalArgumentException> {
                if (littleEndian) sink.writeListLe(listOf(1)) { throw failure }
                else sink.writeList(listOf(1)) { throw failure }
            })
        }
    }
}