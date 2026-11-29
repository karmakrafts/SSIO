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
import dev.karmakrafts.ssio.api.ExperimentalSsioApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.io.Buffer
import kotlin.math.min

/**
 * An asynchronous byte source with an ordered chain of buffer transformations.
 *
 * Register stages with [transform] and read the pipeline through [AsyncRawSource.readAtMostTo].
 * Stages run on individual chunks as they are read, rather than on the entire source at once.
 * Pipeline configuration and reads must not be performed concurrently.
 *
 * Pipelines created by [asPipeline] own their source: closing a pipeline also closes that source.
 */
@ExperimentalSsioApi
public interface IoPipeline : AsyncRawSource {
    /**
     * Appends [transform] to this pipeline's transformation chain.
     *
     * Stages run in registration order during subsequent reads. Each stage receives the preceding
     * stage's output, or the source chunk for the first stage, and an empty output buffer.
     * Registering a stage does not read or transform any data immediately.
     *
     * @param transform the operation that consumes input bytes and writes output bytes
     * @return this pipeline, with the additional stage registered
     */
    public fun transform(transform: IoTransform): IoPipeline

    /**
     * Maps the current output buffer to a value and then closes this pipeline.
     *
     * This operation does not read the source or execute the transformation chain. It passes the
     * current output buffer directly to [transform]; it does not collect previously read chunks.
     * The buffer's contents reflect the current pipeline state, not the complete transformed source.
     *
     * Closing is attempted in a non-cancellable context even if [transform] throws or the calling
     * coroutine is cancelled. Exceptions from mapping or closing propagate to the caller; a closing
     * exception takes precedence if both operations fail.
     *
     * @param R the type of the mapped value
     * @param transform the operation that converts the current output buffer to a value
     * @return the value produced by [transform], if closing succeeds
     */
    public suspend fun <R> mapAndClose(transform: Data2ObjectTransform<R>): R
}

@ExperimentalSsioApi
private data class IoPipelineImpl(
    private val source: AsyncRawSource
) : IoPipeline {
    companion object {
        private const val CHUNK_SIZE: Int = 4096
    }

    private val backBuffer: Buffer = Buffer()
    private val frontBuffer: Buffer = Buffer()
    private var opIndex: Int = 0
    private val transforms: ArrayList<IoTransform> = ArrayList(8)

    private inline val currentInput: Buffer
        get() = if (opIndex and 1 == 0) backBuffer else frontBuffer

    private inline val currentOutput: Buffer
        get() = if (opIndex and 1 == 1) backBuffer else frontBuffer

    override fun transform(transform: IoTransform): IoPipeline {
        transforms += transform
        return this
    }

    override suspend fun <R> mapAndClose(transform: Data2ObjectTransform<R>): R {
        return try {
            transform(currentOutput)
        }
        finally {
            withContext(NonCancellable) {
                close()
            }
        }
    }

    override suspend fun readAtMostTo(sink: Buffer, byteCount: Long): Long {
        require(byteCount >= 0) { "byteCount must be non-negative" }
        var remaining = byteCount
        var readTotal = 0L
        while (remaining > 0) {
            if (currentOutput.size == 0L) {
                backBuffer.clear()
                frontBuffer.clear()
                opIndex = 0
                val toRead = min(remaining, CHUNK_SIZE.toLong())
                if (source.readAtMostTo(currentInput, toRead) == -1L) {
                    return if (readTotal == 0L) -1L else readTotal
                }
                for (transform in transforms) {
                    currentOutput.clear()
                    transform(currentInput, currentOutput)
                    opIndex++
                }
                opIndex++
            }
            val chunkSize = min(remaining, currentOutput.size)
            remaining -= chunkSize
            readTotal += chunkSize
            sink.write(currentOutput, chunkSize)
        }
        return readTotal
    }

    override suspend fun close() {
        source.close()
        backBuffer.clear()
        frontBuffer.clear()
    }

    override fun closeAbruptly() {
        source.closeAbruptly()
        backBuffer.clear()
        frontBuffer.clear()
    }
}

/**
 * Wraps this source in a new [IoPipeline] with no transformation stages registered.
 *
 * Creating the pipeline does not read this source. The pipeline uses this source directly,
 * without copying it, and delegates both normal and abrupt closing to it. Do not read from or
 * close the source independently while using the pipeline.
 *
 * @receiver the source that supplies the pipeline's input bytes
 * @return a new pipeline backed by this source
 */
@ExperimentalSsioApi
public fun AsyncRawSource.asPipeline(): IoPipeline = IoPipelineImpl(this)