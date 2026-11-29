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

package dev.karmakrafts.ssio.uring

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.pointed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.io.IOException
import liburing.io_uring_prep_nop
import platform.posix.EBADF
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalForeignApi::class)
class URingBackendTest {
    @Test
    fun rejectInvalidRingEntryCounts() {
        if (!isUringAvailable) return
        for (entries in listOf(0U, 3U, 6U)) {
            assertFailsWith<IllegalArgumentException> { URing(entries) }
        }
    }

    @Test
    fun reportCompletionErrors(): Unit = runTest(timeout = 30.seconds) {
        if (!isUringAvailable) return@runTest
        assertFailsWith<IOException> {
            URingDispatcher.op { it.prepareFlush(-1) }
        }
    }

    @Test
    fun discardSubmissionAfterFatalSubmit() = runTest(timeout = 30.seconds) {
        if (!isUringAvailable) return@runTest
        URing(2U).use { ring ->
            io_uring_prep_nop(ring.createSubmission().address)
            val fd = ring.address.pointed.enter_ring_fd
            try {
                ring.address.pointed.enter_ring_fd = -1
                assertEquals(-EBADF, ring.submit())
                assertTrue(ring.discardPendingSubmission())
                assertFalse(ring.discardPendingSubmission())
            }
            finally {
                ring.address.pointed.enter_ring_fd = fd
            }
            assertEquals(0, ring.submit())
            io_uring_prep_nop(ring.createSubmission().address)
            assertEquals(1, ring.submit())
            // A consumed SQE must remain owned by the kernel until its CQE arrives.
            assertFalse(ring.discardPendingSubmission())
            val completions = ArrayList<URingCompletionQueueEntry>()
            while (ring.peekCompletions(completions, 1) == 0) yield()
            assertEquals(0, completions.single().result)
            ring.advance(1)
        }
    }

    @Test
    fun recoverFromPreparationFailure() = runTest(timeout = 30.seconds) {
        if (!isUringAvailable) return@runTest
        assertFailsWith<IllegalArgumentException> {
            URingDispatcher.op { throw IllegalArgumentException("Preparation failed") }
        }
        assertEquals(0, URingDispatcher.op { io_uring_prep_nop(it.address) })
    }

    @Test
    fun completeConcurrentAndShrinkingBatches() = runTest(timeout = 30.seconds) {
        if (!isUringAvailable) return@runTest
        repeat(4) {
            val results = List(URingDispatcher.RING_ENTRIES * 2) {
                async(Dispatchers.Default) {
                    URingDispatcher.op { entry -> io_uring_prep_nop(entry.address) }
                }
            }.awaitAll()
            assertEquals(List(results.size) { 0 }, results)
            repeat(3) {
                assertEquals(0, URingDispatcher.op { entry -> io_uring_prep_nop(entry.address) })
            }
        }
    }
}