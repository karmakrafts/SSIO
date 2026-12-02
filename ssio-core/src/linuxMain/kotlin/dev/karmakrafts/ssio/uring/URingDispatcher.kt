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

import dev.karmakrafts.filament.Thread
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.staticCFunction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.io.IOException
import platform.posix.EAGAIN
import platform.posix.EBUSY
import platform.posix.EINTR
import platform.posix.atexit
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicReference

@OptIn(ExperimentalForeignApi::class)
internal object URingDispatcher {
    const val RING_ENTRIES: Int = 256
    const val COMPLETION_BATCH_SIZE: Int = 16

    private val isRunning: AtomicBoolean = AtomicBoolean(true)
    private val ring: URing = URing(RING_ENTRIES.toUInt())
    private val sqMutex: Mutex = Mutex() // To serialize SQ access from coroutines
    private val submissionFailure: AtomicReference<IOException?> = AtomicReference(null)

    private val submissions: Semaphore = Semaphore(RING_ENTRIES)

    private val thread: Thread = Thread {
        val completions = ArrayList<URingCompletionQueueEntry>(COMPLETION_BATCH_SIZE)
        while (isRunning.load()) {
            val completionCount = ring.peekCompletions(completions, COMPLETION_BATCH_SIZE)
            if (completionCount == 0) {
                Thread.yield()
                continue
            }
            for (index in 0..<completionCount) {
                val completion = completions[index]
                val deferredRef = completion.data?.asStableRef<CompletableDeferred<Int>>() ?: continue
                deferredRef.get().complete(completion.result) // Complete deferred task with CQE result
                deferredRef.dispose() // Unpin pointer to underlying Kotlin object so it can be GC'd
            }
            ring.advance(completionCount)
        }
    }

    init {
        atexit(staticCFunction<Unit> {
            val self = URingDispatcher
            self.shutdown()
        })
    }

    suspend fun op(action: (URingSubmissionQueueEntry) -> Unit): Int = submissions.withPermit {
        // The caller must keep its buffer pinned until the kernel has finished using it.
        withContext(NonCancellable) {
            val completable = CompletableDeferred<Int>()
            sqMutex.withLock {
                submissionFailure.load()?.let { throw it }
                check(isRunning.load()) { "URingDispatcher is already shut down" }
                val submission = ring.createSubmission()
                try {
                    action(submission)
                } catch (throwable: Throwable) {
                    ring.discardPendingSubmission()
                    throw throwable
                }
                val deferredRef = StableRef.create(completable)
                submission.setData(deferredRef.asCPointer())
                var result: Int
                do {
                    result = ring.submit()
                    if (result == -EINTR || result == -EAGAIN || result == -EBUSY) yield()
                }
                while (result == -EINTR || result == -EAGAIN || result == -EBUSY)
                if (result <= 0) {
                    // Only an unconsumed SQE is safe to release here. In-flight requests
                    // still complete through the CQ, keeping their callers' buffers pinned.
                    val discarded = ring.discardPendingSubmission()
                    if (result < 0 || discarded) {
                        val failure = IOException("io_uring submission failed: ${-result}")
                        submissionFailure.store(failure)
                        if (discarded) {
                            deferredRef.dispose()
                            completable.completeExceptionally(failure)
                        }
                    }
                }
            }
            val result = completable.await()
            submissionFailure.load()?.let { throw it }
            if (result < 0) throw IOException("io_uring operation failed: ${-result}")
            result
        }
    }

    fun shutdown() {
        if (!isRunning.compareAndSet(expectedValue = true, newValue = false)) return
        thread.join()
        ring.close()
    }
}