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

import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlin.test.Test
import kotlin.test.assertEquals

class RandomAsyncSourceTest {
    @Test
    fun appendsRequestedByteCountWithoutChangingExistingData() = runTest {
        for (byteCount in listOf(0L, 1L, 63L, 64L)) {
            val output = Buffer().apply { writeInt(0x12345678) }
            assertEquals(byteCount, RandomAsyncSource.readAtMostTo(output, byteCount))
            assertEquals(byteCount + 4, output.size)
            assertEquals(0x12345678, output.readInt())
            assertEquals(byteCount, output.size)
        }
    }

    @Test
    fun singletonRemainsUsableAfterEitherCloseMode() = runTest {
        RandomAsyncSource.close()
        RandomAsyncSource.closeAbruptly()
        val output = Buffer()
        assertEquals(1L, RandomAsyncSource.readAtMostTo(output, 1))
        assertEquals(1L, output.size)
    }
}