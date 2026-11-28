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

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * A resource that can be closed asynchronously.
 */
public interface AsyncCloseable {
    /**
     * Closes the resource asynchronously.
     *
     * This method should release any resources held by the object.
     */
    public suspend fun close()

    /**
     * Closes the resource abruptly, without waiting for pending operations to complete.
     *
     * This method is intended to be used in cases where a quick shutdown is required,
     * potentially leaving the resource in an inconsistent state.
     */
    public fun closeAbruptly()
}

/**
 * Executes the given [block] with this resource and then closes it correctly whether an exception
 * is thrown or not.
 *
 * @param block the block to execute.
 * @return the result of the [block].
 */
public suspend inline fun <T : AsyncCloseable, R> T.use(block: suspend (T) -> R): R {
    return try {
        block(this)
    }
    finally {
        withContext(NonCancellable) {
            close()
        }
    }
}