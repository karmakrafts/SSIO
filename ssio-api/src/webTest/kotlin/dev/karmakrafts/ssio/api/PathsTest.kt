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

import kotlin.test.Test
import kotlin.test.assertEquals

class PathsTest {
    @Test
    fun `Initialize platform path separator`() {
        val expected = if (isNode && getNodePlatform() == "win32") "\\" else "/"
        assertEquals(expected, Paths.separator)
    }

    @Test
    fun `Join path segments`() {
        val path = Path("foo") / "bar" / "test.txt"
        assertEquals(listOf("foo", "bar", "test.txt").joinToString(Paths.separator), path.toString())
        assertEquals(Path("foo") / "bar", path.parent)
    }
}