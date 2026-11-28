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

@file:OptIn(ExperimentalWasmJsInterop::class)

package dev.karmakrafts.ssio.api

private const val BROWSER_SEPARATOR: String = "/"

// We do this because we cannot suspend for retrieving the separator
private fun getNodePathSeparator(): String = js("""require('path').sep""")

private fun getPathSeparator(): String {
    return if (isNode) getNodePathSeparator()
    else BROWSER_SEPARATOR
}

public actual object Paths {
    public actual val separator: String = getPathSeparator()
    public actual val driveSeparator: String? = null
    public actual val currentDirectoryDelimiter: String = "."
    public actual val parentDirectoryDelimiter: String = ".."
    public actual val extensionDelimiter: String = "."
}