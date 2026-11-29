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

package dev.karmakrafts.ssio.uring

import dev.karmakrafts.ssio.api.AsyncRawSink
import dev.karmakrafts.ssio.cio.NativeFile
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.Buffer
import kotlinx.io.EOFException
import kotlinx.io.IOException
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong
import kotlin.math.min

@OptIn(ExperimentalForeignApi::class)
internal class URingFileSink( // @formatter:off
    private val file: NativeFile,
) : AsyncRawSink { // @formatter:on
    companion object {
        private const val CHUNK_SIZE: Int = 4096
    }

    private val isClosed: AtomicBoolean = AtomicBoolean(false)
    private val offset: AtomicLong = AtomicLong(0L)
    private val buffer: ByteArray = ByteArray(CHUNK_SIZE)
    private val mutex: Mutex = Mutex()

    override suspend fun write(source: Buffer, byteCount: Long): Unit = mutex.withLock {
        check(!isClosed.load()) { "URingFileSink is already closed" }
        require(byteCount >= 0L) { "byteCount must not be negative" }
        var remaining = min(byteCount, source.size)
        while (remaining > 0) {
            val chunkSize = min(CHUNK_SIZE.toLong(), remaining).toInt()
            val bytesRead = source.readAtMostTo(buffer, 0, chunkSize)
            if (bytesRead <= 0) throw EOFException("Not enough bytes in source")
            buffer.usePinned { pinnedBuffer ->
                var written = 0
                while (written < bytesRead) {
                    val bytesWritten = URingDispatcher.op { entry ->
                        entry.prepareWrite(
                            fd = file.fd,
                            buf = pinnedBuffer.addressOf(written),
                            size = (bytesRead - written).toUInt(),
                            offset = offset.load().toULong()
                        )
                    }
                    if (bytesWritten == 0) throw IOException("io_uring write made no progress")
                    val _ = offset.fetchAndAdd(bytesWritten.toLong())
                    written += bytesWritten
                }
            }
            remaining -= bytesRead
        }
    }

    override suspend fun flush(): Unit = mutex.withLock {
        check(!isClosed.load()) { "URingFileSink is already closed" }
        URingDispatcher.op { entry ->
            entry.prepareFlush(file.fd)
        }
    }

    override suspend fun close() = mutex.withLock {
        check(isClosed.compareAndSet(expectedValue = false, newValue = true)) {
            "URingFileSink is already closed"
        }
        file.close()
    }

    override fun closeAbruptly() {
        check(isClosed.compareAndSet(expectedValue = false, newValue = true)) {
            "URingFileSink is already closed"
        }
        file.closeAbruptly()
    }
}