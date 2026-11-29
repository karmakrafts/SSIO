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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PathTest {
    @Test
    fun joinsPathSegmentsAndFindsParent() {
        val path = Path("foo") / "bar" / "test.txt"
        assertEquals(listOf("foo", "bar", "test.txt").joinToString(Paths.separator), path.toString())
        assertEquals(Path("foo") / "bar", path.parent)
        assertEquals("test.txt", path.name)
        assertFalse(path.isAbsolute)
    }

    @Test
    fun pathAndStringConstructorsProduceEquivalentPaths() {
        val expected = Path("foo") / "bar" / "baz"
        assertEquals(expected, Path("foo", "bar", "baz"))
        assertEquals(expected, Path(Path("foo"), "bar", "baz"))
        assertEquals(expected, Path("foo") / Path("bar", "baz"))
        assertEquals(expected.hashCode(), Path("foo", "bar", "baz").hashCode())
    }

    @Test
    fun joinsEmptyAndRootBasesWithoutExtraSeparators() {
        assertEquals(Path("foo", "bar"), Path("", "", "foo", "", "bar", ""))
        assertEquals(Path("foo", "bar"), Path("foo${Paths.separator}", "bar"))
        val root = Path(Paths.separator)
        assertEquals(Path("${Paths.separator}foo${Paths.separator}bar"), Path(root, "foo", "bar"))
        assertTrue((root / "foo").isAbsolute)
    }

    @Test
    fun segmentsExcludeLeadingTrailingAndRepeatedSeparators() {
        val separator = Paths.separator
        val path = Path("${separator}foo$separator${separator}bar$separator")
        assertEquals(listOf("foo", "bar"), path.getSegments())
        assertEquals(emptyList(), Path("").getSegments())
        assertEquals(emptyList(), Path(separator).getSegments())
    }

    @Test
    fun singleSegmentAndEmptyPathsHaveNoParent() {
        assertNull(Path("foo").parent)
        assertEquals("foo", Path("foo").name)
        assertNull(Path("").parent)
        assertEquals("", Path("").name)
        assertFalse(Path("").isAbsolute)
        assertNull(Path("foo").getDriveLetter())
    }

    @Test
    fun normalizesRelativePathsAndPreservesRelativeForm() {
        val path = Path("foo", ".", "bar", "..", "baz", ".")
        assertEquals(Path("foo", "baz"), path.normalize())
        assertFalse(path.normalize().isAbsolute)
        assertEquals(path.normalize(), path.normalize().normalize())
        assertEquals(Path(""), Path(".").normalize())
        assertEquals(Path(""), Path("foo", "..").normalize())
    }

    @Test
    fun normalizesAbsolutePathsAndPreservesRoot() {
        val root = Path(Paths.separator)
        val path = root / "foo" / "." / "bar" / ".." / "baz"
        assertEquals(root / "foo" / "baz", path.normalize())
        assertTrue(path.normalize().isAbsolute)
        assertEquals(root, (root / "foo" / "..").normalize())
        assertEquals(root, root.normalize())
    }

    @Test
    fun preservesWindowsDriveWhenNormalizing() {
        if (Paths.separator != "\\") return
        val root = Path("C:\\")
        assertTrue(root.isAbsolute)
        assertEquals("C:", root.getDriveLetter())
        assertEquals(root / "foo", (root / "foo" / "bar" / "..").normalize())
        assertEquals(root, root.normalize())
    }

    @Test
    @OptIn(DelicateSsioApi::class)
    fun convertsToAndFromKotlinxIoPaths() {
        for (path in listOf(Path("foo"), Path("foo", "bar.txt"), Path(Paths.separator) / "foo")) {
            assertEquals(path.toString(), path.toKxio().toString())
            assertEquals(path, path.toKxio().toSsio())
        }
    }

    @Test
    fun directoryDelimitersAreStableAcrossPlatforms() {
        assertEquals(".", Paths.currentDirectoryDelimiter)
        assertEquals("..", Paths.parentDirectoryDelimiter)
        assertEquals(".", Paths.extensionDelimiter)
    }
}