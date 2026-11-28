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

import js.coroutines.promise
import kotlinx.benchmark.Benchmark
import kotlinx.benchmark.Blackhole
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlin.js.Promise

actual abstract class AsyncBenchmark<T> {
    actual abstract suspend fun run(blackHole: Blackhole): T

    @OptIn(ExperimentalWasmJsInterop::class, DelicateCoroutinesApi::class)
    @Benchmark
    fun invoke(blackHole: Blackhole): Promise<Nothing?> = GlobalScope.promise {
        blackHole.consume(run(blackHole))
        null
    }.unsafeCast<Promise<Nothing?>>() // Don't remove the explicit type arg, otherwise it can't be inferred
}