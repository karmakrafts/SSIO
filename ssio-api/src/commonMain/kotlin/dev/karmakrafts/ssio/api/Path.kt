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

import kotlin.jvm.JvmInline
import kotlinx.io.files.Path as KxioPath

/**
 * Platform-independent representation of a filesystem path.
 *
 * Implementations are provided per platform via the `expect/actual` mechanism.
 */
@JvmInline
public value class Path(private val value: String) {
    public val isAbsolute: Boolean
        get() = value.startsWith(Paths.separator) || getDriveLetter() != null

    public val parent: Path?
        get() {
            if (Paths.separator !in value) return null
            return Path(value.substringBeforeLast(Paths.separator))
        }

    public val name: String
        get() {
            return if (Paths.separator in value) value.substringAfterLast(Paths.separator)
            else value
        }

    override fun toString(): String = value
}

/**
 * Converts this SSIO [Path] to kotlinx-io's [KxioPath].
 *
 * @return the corresponding kotlinx-io [KxioPath] representing the same filesystem path.
 */
public expect fun Path.toKxio(): KxioPath

/**
 * Converts kotlinx-io's [KxioPath] to SSIO's [Path].
 *
 * @return the corresponding SSIO [Path] representing the same filesystem path.
 */
public expect fun KxioPath.toSsio(): Path

/**
 * Creates a new sub-path from the given base path and path segments.
 * The newly created sub-path will be normalized after concatenation.
 *
 * @param base The base path to create the new sub-path from.
 * @param segments The path segments to concatenate with the given base path.
 *  Segments must not contain [Paths.separator]. `.` and `..` are allowed as segments.
 * @return A new Path instance
 */
public fun Path(base: Path, vararg segments: String): Path {
    var rawBase = base.toString()
    val cleanSegments = segments.filterNot(String::isEmpty)
    return Path(
        when {
            rawBase.isEmpty() -> cleanSegments.joinToString(Paths.separator)
            rawBase == Paths.separator -> "${Paths.separator}${cleanSegments.joinToString(Paths.separator)}"
            else -> {
                if (rawBase.endsWith(Paths.separator)) rawBase = rawBase.dropLast(1)
                "$rawBase${Paths.separator}${cleanSegments.joinToString(Paths.separator)}"
            }
        }
    )
}

/**
 * Creates a new sub-path from the given base path string and path segments.
 * The newly created sub-path will be normalized after concatenation.
 *
 * @param base The base path to create the new sub-path from.
 *  This may contain [Paths.separator], `.` and `..`.
 * @param segments The path segments to concatenate with the given base path.
 *  Segments must not contain [Paths.separator]. `.` and `..` are allowed as segments.
 * @return A new Path instance
 */
public fun Path(base: String, vararg segments: String): Path = Path(Path(base), *segments)

/**
 * Splits this path into its non-empty name segments.
 *
 * @return a list of path name elements excluding empty segments that may result from leading/trailing separators.
 */
public fun Path.getSegments(): List<String> = toString().split(Paths.separator).filterNot(String::isEmpty)

/**
 * Normalizes this path by evaluating any `.` and `..` elements.
 * For an absolute path, this function shall always return an absolute path.
 * For a relative path, the same thing goes.
 *
 * @return The normalized form of this Path.
 */
public fun Path.normalize(): Path {
    val normalized = ArrayDeque<String>()
    val segments = toString().split(Paths.separator).filterNot(String::isEmpty)
    val driveLetter = getDriveLetter()
    for (index in segments.indices) {
        if (driveLetter != null && index == 0) continue // Skip drive letter if present
        when (val segment = segments[index]) {
            Paths.currentDirectoryDelimiter -> {} // Ignore this
            Paths.parentDirectoryDelimiter -> normalized.removeLast()
            else -> normalized += segment
        }
    }
    val driveLetterPrefix = driveLetter ?: ""
    return if (isAbsolute) Path("$driveLetterPrefix${Paths.separator}${normalized.joinToString(Paths.separator)}")
    else Path("$driveLetterPrefix${normalized.joinToString(Paths.separator)}")
}

/**
 * Retrieves the drive letter associated with this path
 * if present, returns null otherwise.
 *
 * For example, on Windows, when calling this function
 * on the path `"C:\Users\Person"`, it would yield the string `"C:"`.
 *
 * @return The drive letter associated with this path if present,
 *  null otherwise.
 */
public fun Path.getDriveLetter(): String? {
    val separator = Paths.driveSeparator ?: return null
    val value = toString()
    return when {
        separator in value -> value.substring(0, value.indexOf(separator) + separator.length)
        else -> null
    }
}

/**
 * Joins this path with a single [other] segment.
 *
 * @param other The segment to append to this path. Must not contain [Paths.separator].
 * @return A new Path representing the concatenation of this path and [other].
 */
public operator fun Path.div(other: String): Path = Path(this, other)

/**
 * Joins this path with all segments of [other].
 *
 * @param other The path whose segments will be appended to this path.
 * @return A new Path representing the concatenation of this path and [other].
 */
public operator fun Path.div(other: Path): Path = Path(this, *other.getSegments().toTypedArray())

/**
 * Returns the filename without its last extension (e.g., `file` from `file.txt`).
 *
 * @return the filename without the last extension segment.
 */
public fun Path.getFileNameWithoutExtension(): String = name.substringAfterLast(Paths.extensionDelimiter, name)

/**
 * Returns the last extension of the filename (e.g., `txt` from `file.txt`).
 *
 * @return the last extension segment of the filename, or an empty string if no dot is present.
 */
public fun Path.getExtension(): String = name.substringBeforeLast(Paths.extensionDelimiter, "")