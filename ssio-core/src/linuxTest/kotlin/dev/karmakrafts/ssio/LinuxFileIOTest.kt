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

package dev.karmakrafts.ssio

import dev.karmakrafts.ssio.api.AsyncRawSink
import dev.karmakrafts.ssio.api.AsyncRawSource
import dev.karmakrafts.ssio.api.Path
import dev.karmakrafts.ssio.api.div
import dev.karmakrafts.ssio.api.use
import dev.karmakrafts.ssio.cio.CIOFileSink
import dev.karmakrafts.ssio.cio.CIOFileSource
import dev.karmakrafts.ssio.cio.NativeFile
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.IOException
import kotlinx.io.readByteArray
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.uuid.Uuid

class LinuxFileIOTest {
    private suspend fun withPath(block: suspend (Path) -> Unit) {
        val directory = AsyncSystemFileSystem.getTempDirectory() / "ssio_linux_${Uuid.random()}"
        val path = directory / "data.bin"
        try {
            block(path)
        }
        finally {
            AsyncSystemFileSystem.delete(path, mustExist = false)
            AsyncSystemFileSystem.delete(directory, mustExist = false)
        }
    }

    private suspend fun checkReadWrite(
        source: suspend (Path) -> AsyncRawSource,
        sink: suspend (Path, Boolean) -> AsyncRawSink
    ) = withPath { path ->
        val data = ByteArray(10003) { (it * 31).toByte() }
        sink(path, false).use { output ->
            val buffer = Buffer().apply { write(data) }
            output.write(buffer, 17)
            output.write(buffer, buffer.size)
            assertEquals(0L, buffer.size)
            output.flush()
        }
        source(path).use { input ->
            val buffer = Buffer()
            assertEquals(0L, input.readAtMostTo(buffer, 0))
            assertEquals(17L, input.readAtMostTo(buffer, 17))
            assertEquals(data.size - 17L, input.readAtMostTo(buffer, data.size * 2L))
            assertEquals(-1L, input.readAtMostTo(buffer, 1))
            assertEquals(0L, input.readAtMostTo(buffer, 0))
            assertContentEquals(data, buffer.readByteArray())
            assertFailsWith<IllegalArgumentException> { input.readAtMostTo(buffer, -1) }
        }
        sink(path, false).use { output ->
            val buffer = Buffer().apply { writeByte(42) }
            assertFailsWith<IllegalArgumentException> { output.write(buffer, -1) }
            assertEquals(1L, buffer.size)
            output.write(buffer, 1)
        }
        sink(path, true).use { output ->
            output.write(Buffer().apply { writeByte(43) }, 1)
        }
        source(path).use { input ->
            val buffer = Buffer()
            assertEquals(2L, input.readAtMostTo(buffer, 8192))
            assertContentEquals(byteArrayOf(42, 43), buffer.readByteArray())
            assertEquals(-1L, input.readAtMostTo(buffer, 1))
        }
    }

    @Test
    fun cioReadWrite() = runTest {
        checkReadWrite(
            { CIOFileSource(NativeFile.create(it)) },
            { path, append -> CIOFileSink(NativeFile.create(path, writable = true, append = append)) }
        )
    }

    @Test
    fun systemReadWrite() = runTest {
        checkReadWrite(AsyncSystemFileSystem::source, AsyncSystemFileSystem::sink)
    }

    @Test
    fun missingSourceDoesNotCreateFile() = runTest {
        withPath { path ->
            assertFailsWith<IOException> { AsyncSystemFileSystem.source(path).close() }
            assertFalse(AsyncSystemFileSystem.exists(path))
            assertFalse(AsyncSystemFileSystem.exists(path.parent!!))
        }
    }

    @Test
    fun cioPropagatesReadWriteAndFlushErrors() = runTest {
        withPath { path ->
            CIOFileSink(NativeFile.create(path, writable = true)).close()
            CIOFileSource(NativeFile(path, platform.posix.O_WRONLY)).use { input ->
                assertFailsWith<IOException> { input.readAtMostTo(Buffer(), 1) }
            }
            CIOFileSink(NativeFile.create(path)).use { output ->
                assertFailsWith<IOException> { output.write(Buffer().apply { writeByte(1) }, 1) }
            }
            val invalid = NativeFile(-1)
            assertFailsWith<IOException> { invalid.flush() }
        }
    }
}