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

import dev.karmakrafts.ssio.api.AsyncRawSource
import kotlinx.coroutines.delay
import kotlinx.io.Buffer
import kotlin.math.min
import kotlin.time.Duration.Companion.milliseconds

internal class PipelineTestSource(
    bytes: ByteArray = byteArrayOf(), private val chunkSize: Long = Long.MAX_VALUE
) : AsyncRawSource {
    val data: Buffer = Buffer().apply { write(bytes) }
    val requests: MutableList<Long> = ArrayList()
    var closeCount: Int = 0
    var abruptCloseCount: Int = 0
    var readFailure: Throwable? = null
    var closeFailure: Throwable? = null

    override suspend fun readAtMostTo(sink: Buffer, byteCount: Long): Long {
        requests += byteCount
        readFailure?.let { throw it }
        return data.readAtMostTo(sink, min(byteCount, chunkSize))
    }

    override suspend fun close() {
        delay(1.milliseconds)
        closeCount++
        closeFailure?.let { throw it }
    }

    override fun closeAbruptly() {
        abruptCloseCount++
    }
}