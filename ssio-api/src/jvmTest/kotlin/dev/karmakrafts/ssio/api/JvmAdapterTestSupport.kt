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

import kotlinx.coroutines.yield
import kotlinx.io.Buffer
import java.io.IOException

internal class JvmTestAsyncSource(bytes: ByteArray = byteArrayOf()) : AsyncRawSource {
    val data = Buffer().apply { write(bytes) }
    val requests = mutableListOf<Long>()
    var lastSink: Buffer? = null
    var closeCount = 0
    var abruptCloseCount = 0
    var readFailure: IOException? = null
    var closeFailure: IOException? = null

    override suspend fun readAtMostTo(sink: Buffer, byteCount: Long): Long {
        yield()
        lastSink = sink
        requests += byteCount
        readFailure?.let { throw it }
        require(byteCount >= 0L)
        return data.readAtMostTo(sink, byteCount)
    }

    override suspend fun close() {
        yield()
        closeCount++
        closeFailure?.let { throw it }
    }

    override fun closeAbruptly() {
        abruptCloseCount++
    }
}

internal class JvmTestAsyncSink : AsyncRawSink {
    val data = Buffer()
    val events = mutableListOf<String>()
    val requests = mutableListOf<Long>()
    var lastSource: Buffer? = null
    var abruptCloseCount = 0
    var writeFailure: IOException? = null
    var flushFailure: IOException? = null
    var closeFailure: IOException? = null

    override suspend fun write(source: Buffer, byteCount: Long) {
        yield()
        lastSource = source
        requests += byteCount
        events += "write"
        writeFailure?.let { throw it }
        require(byteCount >= 0L)
        data.write(source, byteCount)
    }

    override suspend fun flush() {
        yield()
        events += "flush"
        flushFailure?.let { throw it }
    }

    override suspend fun close() {
        yield()
        events += "close"
        closeFailure?.let { throw it }
    }

    override fun closeAbruptly() {
        abruptCloseCount++
    }
}