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

import dev.karmakrafts.ssio.api.div
import dev.karmakrafts.ssio.api.use
import dev.karmakrafts.ssio.cio.CIOFileSink
import dev.karmakrafts.ssio.cio.CIOFileSource
import dev.karmakrafts.ssio.cio.NativeFile
import dev.karmakrafts.ssio.uring.URing
import dev.karmakrafts.ssio.uring.URingCompletionQueueEntry
import dev.karmakrafts.ssio.uring.isUringAvailable
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.toKStringFromUtf8
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import platform.posix.getenv
import platform.posix.strerror
import kotlin.experimental.ExperimentalNativeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
class URingTest {
    @Test
    fun checkIfAvailable() = runTest {
        println("io_uring available: $isUringAvailable")
        if (getenv("SSIO_DISABLE_URING") != null) assertFalse(isUringAvailable)
        if (isUringAvailable) {
            URing(8U).close()
        }
        else {
            assertFailsWith<IllegalStateException> { URing(8U) }
            val path = AsyncSystemFileSystem.getTempDirectory() / "ssio_fallback_${Uuid.random()}.bin"
            try {
                AsyncSystemFileSystem.sink(path).use { assertIs<CIOFileSink>(it) }
                AsyncSystemFileSystem.source(path).use { assertIs<CIOFileSource>(it) }
            }
            finally {
                AsyncSystemFileSystem.delete(path, mustExist = false)
            }
        }
    }

    @Test
    fun readAndWriteFile() = runTest {
        if (!isUringAvailable) {
            assertFailsWith<IllegalStateException> { URing(8U) }
            return@runTest
        }
        val testData = "Hello, World!"
        val path = AsyncSystemFileSystem.getTempDirectory() / "ssio_uring_${Uuid.random()}.bin"
        try {
            URing(8U).use { ring ->
                suspend fun awaitCompletion(): Int {
                    val completions = ArrayList<URingCompletionQueueEntry>(1)
                    while (ring.peekCompletions(completions, 1) == 0) yield()
                    val result = completions.single().result
                    ring.advance(1)
                    assertTrue(result >= 0, "IO error: ${strerror(-result)?.toKStringFromUtf8()}")
                    return result
                }
                NativeFile.create(path, writable = true).use { file ->
                    val data = testData.encodeToByteArray()
                    data.usePinned { pinnedData ->
                        ring.createSubmission().prepareWrite(file.fd, pinnedData.addressOf(0), data.size.toUInt())
                        assertEquals(1, ring.submit())
                        assertEquals(data.size, awaitCompletion())
                    }
                }
                NativeFile.create(path).use { file ->
                    val buffer = ByteArray(4096)
                    buffer.usePinned { pinnedBuffer ->
                        ring.createSubmission().prepareRead(file.fd, pinnedBuffer.addressOf(0), buffer.size.toUInt())
                        assertEquals(1, ring.submit())
                        val readTotal = awaitCompletion()
                        assertEquals(testData, buffer.decodeToString(0, readTotal))
                    }
                }
            }
        }
        finally {
            AsyncSystemFileSystem.delete(path, mustExist = false)
        }
    }
}