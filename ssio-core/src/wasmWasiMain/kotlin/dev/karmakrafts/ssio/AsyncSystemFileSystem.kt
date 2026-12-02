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

import dev.karmakrafts.ssio.api.AsyncFileSystem
import dev.karmakrafts.ssio.api.AsyncRawSink
import dev.karmakrafts.ssio.api.AsyncRawSource
import dev.karmakrafts.ssio.api.Path
import dev.karmakrafts.ssio.api.div
import dev.karmakrafts.ssio.api.toKxio
import dev.karmakrafts.ssio.api.toSsio
import kotlinx.io.files.SystemFileSystem

private object AsyncFileSystemImpl : AbstractAsyncFileSystem() {
    private val workingDirectory: Path = SystemFileSystem.resolve(Path(".").toKxio()).toSsio()
    private val tempDirectory: Path = workingDirectory / ".temp"

    override suspend fun getWorkingDirectory(): Path = workingDirectory
    override suspend fun getTempDirectory(): Path = tempDirectory
    override suspend fun sink(path: Path, append: Boolean): AsyncRawSink {
        path.toKxio().parent?.let { SystemFileSystem.createDirectories(it) }
        return WasiFileSink(path, append)
    }

    override suspend fun source(path: Path): AsyncRawSource = WasiFileSource(path)
}

public actual val AsyncSystemFileSystem: AsyncFileSystem = AsyncFileSystemImpl