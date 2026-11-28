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
import kotlinx.io.Buffer

/**
 * A synchronous transformation from an input [Buffer] to an output [Buffer].
 *
 * When invoked by an [IoPipeline], `input` contains the bytes for this stage and `output` is empty.
 * Consume bytes from `input` and write the transformed bytes to `output`; only the output is passed
 * to the next stage. Buffers belong to the pipeline and are reused, so do not retain references to
 * them after the invocation returns.
 *
 * A transform runs once per input chunk and cannot suspend. Exceptions propagate to the caller
 * reading the pipeline.
 */
@ExperimentalSsioApi
public typealias IoTransform = (input: Buffer, output: Buffer) -> Unit

/**
 * A synchronous mapping from a data [Buffer] to a value of type [T].
 *
 * The mapping may consume bytes from `data`. When used with [IoPipeline.mapAndClose], the buffer
 * belongs to the pipeline and must not be retained or returned as the mapped value, since closing
 * the pipeline clears its buffers. The mapping itself does not read the pipeline's source and
 * cannot suspend.
 *
 * @param T the type of the mapped value
 */
@ExperimentalSsioApi
public typealias Data2ObjectTransform<T> = (data: Buffer) -> T