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

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.time.Duration.Companion.milliseconds

class AsyncCloseableTest {
    private class Resource : AsyncCloseable {
        var closeCount: Int = 0
        var abruptCloseCount: Int = 0
        var closeFailure: Throwable? = null

        override suspend fun close() {
            delay(1.milliseconds)
            closeFailure?.let { throw it }
            closeCount++
        }

        override fun closeAbruptly() {
            abruptCloseCount++
        }
    }

    @Test
    fun usePassesReceiverAndReturnsBlockResult() = runTest {
        val resource = Resource()
        val result = resource.use {
            assertSame(resource, it)
            assertEquals(0, it.closeCount)
            delay(1.milliseconds)
            42
        }
        assertEquals(42, result)
        assertEquals(1, resource.closeCount)
        assertEquals(0, resource.abruptCloseCount)
    }

    @Test
    fun useClosesResourceWhenBlockThrows() = runTest {
        val resource = Resource()
        val failure = IllegalArgumentException("block failed")
        assertSame(failure, assertFailsWith<IllegalArgumentException> {
            resource.use { throw failure }
        })
        assertEquals(1, resource.closeCount)
        assertEquals(0, resource.abruptCloseCount)
    }

    @Test
    fun useCompletesSuspendingCleanupAfterCancellation() = runTest {
        val resource = Resource()
        val entered = CompletableDeferred<Unit>()
        val job = launch {
            resource.use {
                entered.complete(Unit)
                awaitCancellation()
            }
        }
        entered.await()
        job.cancelAndJoin()
        assertEquals(1, resource.closeCount)
        assertEquals(0, resource.abruptCloseCount)
    }

    @Test
    fun usePropagatesCloseFailure() = runTest {
        val failure = IllegalStateException("close failed")
        val resource = Resource().apply { closeFailure = failure }
        assertPropagatedFailure(failure, assertFailsWith<IllegalStateException> { resource.use { 42 } })
    }

    @Test
    fun nestedUseClosesInnerResourceBeforeOuterResource() = runTest {
        val outer = Resource()
        val inner = Resource()
        outer.use {
            inner.use {
                assertEquals(0, inner.closeCount)
                assertEquals(0, outer.closeCount)
            }
            assertEquals(1, inner.closeCount)
            assertEquals(0, outer.closeCount)
        }
        assertEquals(1, outer.closeCount)
    }
}