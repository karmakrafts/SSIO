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

@file:JvmName("PathsImpl")

package dev.karmakrafts.ssio.api

import dev.karmakrafts.kplatform.OsFamily
import dev.karmakrafts.kplatform.Platform
import kotlin.jvm.JvmName

public actual object Paths {
    public actual val separator: String = when {
        Platform.os.family == OsFamily.WINDOWS -> "\\"
        else -> "/"
    }

    public actual val driveSeparator: String? = when {
        Platform.os.family == OsFamily.WINDOWS -> ":"
        else -> null
    }

    public actual val currentDirectoryDelimiter: String = "."
    public actual val parentDirectoryDelimiter: String = ".."
    public actual val extensionDelimiter: String = "."
}