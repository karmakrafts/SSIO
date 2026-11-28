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

import kotlinx.io.Source
import kotlinx.io.readIntLe

/**
 * Reads a [List] from this [Source] using the provided [reader].
 *
 * @param reader the reader to use for reading each element
 * @return the list of read elements
 */
public inline fun <T> Source.readList(reader: Source.() -> T): List<T> {
    val size = readInt()
    return if (size == 0) emptyList()
    else (0..<size).map { reader() }
}

/**
 * Reads a [List] from this [Source] using the provided [reader] and little-endian byte order for the size.
 *
 * @param reader the reader to use for reading each element
 * @return the list of read elements
 */
public inline fun <T> Source.readListLe(reader: Source.() -> T): List<T> {
    val size = readIntLe()
    return if (size == 0) emptyList()
    else (0..<size).map { reader() }
}

/**
 * Reads a [Map] from this [Source] using the provided [keyReader] and [valueReader].
 *
 * @param keyReader the reader to use for reading each key
 * @param valueReader the reader to use for reading each value
 * @return the map of read entries
 */
public inline fun <K, V> Source.readMap(keyReader: Source.() -> K, valueReader: Source.() -> V): Map<K, V> {
    val size = readInt()
    return if (size == 0) emptyMap()
    else (0..<size).associate { keyReader() to valueReader() }
}

/**
 * Reads a [Map] from this [Source] using the provided [keyReader] and [valueReader] and little-endian byte order for the size.
 *
 * @param keyReader the reader to use for reading each key
 * @param valueReader the reader to use for reading each value
 * @return the map of read entries
 */
public inline fun <K, V> Source.readMapLe(keyReader: Source.() -> K, valueReader: Source.() -> V): Map<K, V> {
    val size = readIntLe()
    return if (size == 0) emptyMap()
    else (0..<size).associate { keyReader() to valueReader() }
}