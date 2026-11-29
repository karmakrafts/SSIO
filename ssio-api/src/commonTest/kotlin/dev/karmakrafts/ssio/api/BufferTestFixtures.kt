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
import kotlin.math.min
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal fun assertPropagatedFailure(expected: Throwable, actual: Throwable) {
    assertEquals(expected::class, actual::class)
    assertEquals(expected.message, actual.message)
    assertTrue(generateSequence(actual) { it.cause }.any { it === expected })
}

internal class RecordingAsyncSink : AsyncRawSink {
    val data: Buffer = Buffer()
    val events: MutableList<String> = ArrayList()
    val writeSizes: MutableList<Long> = ArrayList()
    var writeFailure: Throwable? = null
    var suspendWrites: Boolean = false

    override suspend fun write(source: Buffer, byteCount: Long) {
        if (suspendWrites) yield()
        writeFailure?.let { throw it }
        events += "write"
        writeSizes += byteCount
        data.write(source, byteCount)
    }

    override suspend fun flush() {
        events += "flush"
    }

    override suspend fun close() {
        events += "close"
    }

    override fun closeAbruptly() {
        events += "closeAbruptly"
    }
}

internal class RecordingAsyncSource(
    bytes: ByteArray = byteArrayOf(), private val chunkSize: Long = Long.MAX_VALUE
) : AsyncRawSource {
    val data: Buffer = Buffer().apply { write(bytes) }
    val requests: MutableList<Long> = ArrayList()
    var closeCount: Int = 0
    var abruptCloseCount: Int = 0
    var readFailure: Throwable? = null

    override suspend fun readAtMostTo(sink: Buffer, byteCount: Long): Long {
        requests += byteCount
        readFailure?.let { throw it }
        return data.readAtMostTo(sink, min(byteCount, chunkSize))
    }

    override suspend fun close() {
        closeCount++
    }

    override fun closeAbruptly() {
        abruptCloseCount++
    }
}