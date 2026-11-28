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

import dev.karmakrafts.ssio.api.ExperimentalSsioApi

/**
 * Appends a stage that moves exactly [byteCount] bytes from each input chunk to its output.
 *
 * The count applies separately to every invocation of the stage, not to the total pipeline output.
 * Any remaining input bytes are not transferred by this stage. The operation fails during reading
 * if a chunk contains fewer than [byteCount] bytes; it does not clamp the count to the chunk size.
 *
 * @param byteCount the non-negative number of bytes to move from each chunk
 * @return this pipeline, with the limiting stage registered
 */
@ExperimentalSsioApi
public fun IoPipeline.limit(byteCount: Long): IoPipeline = transform { input, output ->
    output.write(input, byteCount)
}

/**
 * Appends a stage that discards [byteCount] bytes from each input chunk and transfers the remainder.
 *
 * The count applies separately to every invocation of the stage, not just to the beginning of the
 * source. The operation fails during reading if a chunk contains fewer than [byteCount] bytes.
 *
 * @param byteCount the non-negative number of leading bytes to discard from each chunk
 * @return this pipeline, with the dropping stage registered
 */
@ExperimentalSsioApi
public fun IoPipeline.drop(byteCount: Long): IoPipeline = transform { input, output ->
    input.skip(byteCount)
    input.transferTo(output)
}

/**
 * Appends a stage that extracts bytes from [start] (inclusive) to [end] (exclusive) in each chunk.
 *
 * Offsets are relative to the beginning of each input chunk, not to the beginning of the source.
 * The stage skips [start] bytes, then moves `end - start` bytes to its output. Any trailing input
 * bytes are not transferred by this stage. Bounds are not clamped: invalid offsets or insufficient
 * input cause the buffer operations to fail when the stage runs during reading.
 *
 * @param start the non-negative offset of the first byte to include in each chunk
 * @param end the exclusive end offset in each chunk, no less than [start]
 * @return this pipeline, with the slicing stage registered
 */
@ExperimentalSsioApi
public fun IoPipeline.slice(start: Long, end: Long): IoPipeline = transform { input, output ->
    input.skip(start)
    output.write(input, end - start)
}

/**
 * Appends a slicing stage using [range]'s first value as the start and its last value as the
 * exclusive end offset.
 *
 * This delegates to [slice] with `range.first` and `range.last`. Unlike normal [LongRange]
 * semantics, the last value is excluded: `slice(2L..5L)` selects offsets 2, 3 and 4 in each chunk.
 * The same chunk-local bounds and deferred failure behavior as [slice] apply.
 *
 * @param range the chunk-relative bounds, with a non-negative first value and last >= first
 * @return this pipeline, with the slicing stage registered
 */
@ExperimentalSsioApi
public fun IoPipeline.slice(range: LongRange): IoPipeline = slice(range.first, range.last)