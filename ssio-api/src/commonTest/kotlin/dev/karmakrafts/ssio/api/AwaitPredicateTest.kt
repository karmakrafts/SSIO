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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AwaitPredicateTest {
    @Test
    fun availableChecksExactBoundaryWithoutFetchingOrConsuming() = runTest {
        val buffer = Buffer().apply { write(byteArrayOf(1, 2, 3)) }
        val noFetch: suspend () -> Boolean = { error("available must not fetch") }
        assertTrue(AwaitPredicate.available(0)(Buffer(), noFetch))
        assertTrue(AwaitPredicate.available(2)(buffer, noFetch))
        assertTrue(AwaitPredicate.available(3)(buffer, noFetch))
        assertFalse(AwaitPredicate.available(4)(buffer, noFetch))
        assertEquals(3L, buffer.size)
    }

    @Test
    fun exhaustedFetchesOnlyWhenBufferIsEmpty() = runTest {
        var fetchCount = 0
        val exhausted = AwaitPredicate.exhausted()
        assertTrue(exhausted(Buffer()) { fetchCount++; false })
        assertEquals(1, fetchCount)
        assertFalse(exhausted(Buffer()) { fetchCount++; true })
        assertEquals(2, fetchCount)
        val buffer = Buffer().apply { writeByte(1) }
        assertFalse(exhausted(buffer) { error("buffer still has data") })
        assertEquals(1L, buffer.size)
    }
}