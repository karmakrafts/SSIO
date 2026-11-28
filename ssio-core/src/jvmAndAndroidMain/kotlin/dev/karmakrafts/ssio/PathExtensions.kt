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

import dev.karmakrafts.ssio.api.Path
import java.io.File
import kotlin.io.path.absolutePathString
import java.nio.file.Path as NioPath
import java.nio.file.Paths as NioPaths

public fun Path.toFile(): File = File(toString())
public fun File.toSsioPath(): Path = Path(absolutePath)

public fun Path.toNioPath(): NioPath = NioPaths.get(toString())
public fun NioPath.toSsioPath(): Path = Path(absolutePathString())