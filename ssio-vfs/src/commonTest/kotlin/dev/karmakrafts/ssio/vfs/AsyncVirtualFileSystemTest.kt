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

package dev.karmakrafts.ssio.vfs

import dev.karmakrafts.ssio.api.Path
import dev.karmakrafts.ssio.api.Paths
import dev.karmakrafts.ssio.api.buffered
import dev.karmakrafts.ssio.api.div
import dev.karmakrafts.ssio.api.readPrefixedString
import dev.karmakrafts.ssio.api.use
import dev.karmakrafts.ssio.api.writePrefixedString
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AsyncVirtualFileSystemTest {
    companion object {
        private val root: Path = Path(Paths.separator)
        private val testData: String = """
            Lorem ipsum dolor sit amet, consetetur sadipscing elitr, 
            sed diam nonumy eirmod tempor invidunt ut labore et dolore magna aliquyam erat, sed diam voluptua. 
            At vero eos et accusam et justo duo dolores et ea rebum. 
            Stet clita kasd gubergren, no sea takimata sanctus est Lorem ipsum dolor sit amet. 
            Lorem ipsum dolor sit amet, consetetur sadipscing elitr, 
            sed diam nonumy eirmod tempor invidunt ut labore et dolore magna aliquyam erat, sed diam voluptua. 
            At vero eos et accusam et justo duo dolores et ea rebum. Stet clita kasd gubergren, 
            no sea takimata sanctus est Lorem ipsum dolor sit amet.
        """.trimIndent()
    }

    @Test
    fun resolveSimpleRelativePath() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val root = vfs.resolve(Path(""))
            val relativePath = Path("foo") / "bar" / "test.txt"
            val absolutePath = vfs.resolve(relativePath)
            assertTrue(absolutePath.isAbsolute)
            assertEquals(root / relativePath, absolutePath)
        }
    }

    @Test
    fun resolveComplexRelativePath() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val relativePath = Path("foo") / "bar" / ".." / "test.txt"
            val absolutePath = vfs.resolve(relativePath)
            assertTrue(absolutePath.isAbsolute)
            assertEquals(vfs.resolve(Path("foo") / "test.txt"), absolutePath)
        }
    }

    @Test
    fun createFile() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val path = Path("baz") / "test.txt"
            vfs.sink(path).use {}
            assertTrue(vfs.exists(path))
            assertEquals(0L, assertNotNull(vfs.metadataOrNull(path)).size)
            vfs.delete(path)
            assertFalse(vfs.exists(path))
        }
    }

    @Test
    fun checkIfFileExists() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val path = Path("foo") / "test.txt"
            vfs.delete(path, mustExist = false)
            assertFalse(vfs.exists(path))
            vfs.sink(path).use {}
            assertTrue(vfs.exists(path))
            vfs.delete(path)
        }
    }

    @Test
    fun listFiles() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val dir = Path("foo") / "bar"
            val path = dir / "test.txt"
            vfs.delete(path, mustExist = false)
            assertTrue(vfs.list(dir).isEmpty())
            vfs.sink(path).use {}
            assertEquals(listOf(path), vfs.list(dir))
            vfs.delete(path)
            assertTrue(vfs.list(dir).isEmpty())
        }
    }

    @Test
    fun readAndWriteFile() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val path = Path("baz") / "test2.bin"
            vfs.sink(path).buffered().use { sink ->
                sink.writePrefixedString(testData)
            }
            vfs.source(path).buffered().use { source ->
                assertEquals(testData, source.readPrefixedString())
            }
            vfs.delete(path)
        }
    }

    @Test
    fun customWorkingAndTempDirectoriesAreReturned() = runTest {
        val workingDirectory = root / "workspace"
        val tempDirectory = root / "scratch"
        AsyncVirtualFileSystem(workingDirectory, tempDirectory).use { vfs ->
            assertEquals(workingDirectory, vfs.getWorkingDirectory())
            assertEquals(tempDirectory, vfs.getTempDirectory())
            assertEquals(workingDirectory / "file.bin", vfs.resolve(Path("file.bin")))
        }
    }

    @Test
    fun defaultTempDirectoryIsInsideWorkingDirectory() = runTest {
        AsyncVirtualFileSystem(root / "workspace").use { vfs ->
            assertEquals(root / "workspace" / "tmp", vfs.getTempDirectory())
        }
    }

    @Test
    fun absolutePathsAreNormalizedWithoutWorkingDirectoryPrefix() = runTest {
        AsyncVirtualFileSystem(root / "workspace").use { vfs ->
            assertEquals(root / "other" / "file.bin", vfs.resolve(root / "other" / "child" / ".." / "file.bin"))
        }
    }

    @Test
    fun createDirectoriesCreatesAllParents() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val parent = Path("parent")
            val child = parent / "child"
            vfs.createDirectories(child, mustCreate = true)
            assertTrue(vfs.exists(parent))
            assertTrue(vfs.exists(child))
            val metadata = assertNotNull(vfs.metadataOrNull(child))
            assertTrue(metadata.isDirectory)
            assertFalse(metadata.isRegularFile)
            assertEquals(0L, metadata.size)
            assertEquals(listOf(child), vfs.list(parent))
        }
    }

    @Test
    fun createExistingDirectoryHonorsMustCreate() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val path = Path("directory")
            vfs.createDirectories(path)
            vfs.createDirectories(path, mustCreate = false)
            assertFailsWith<IllegalStateException> { vfs.createDirectories(path, mustCreate = true) }
            assertTrue(vfs.exists(path))
        }
    }

    @Test
    fun relativeDirectoriesUseWorkingDirectory() = runTest {
        AsyncVirtualFileSystem(root / "workspace").use { vfs ->
            vfs.createDirectories(Path("child"))
            assertTrue(vfs.exists(root / "workspace" / "child"))
            assertEquals(listOf(Path("child")), vfs.list(Path("")))
        }
    }

    @Test
    fun relativeFilesAreAccessibleThroughAbsolutePaths() = runTest {
        AsyncVirtualFileSystem(root / "workspace").use { vfs ->
            val relativePath = Path("child") / "file.bin"
            val absolutePath = root / "workspace" / relativePath
            vfs.sink(relativePath).use { it.write(Buffer().apply { writeByte(7) }, 1) }
            assertTrue(vfs.exists(absolutePath))
            val output = Buffer()
            vfs.source(absolutePath).use { assertEquals(1L, it.readAtMostTo(output, 1)) }
            assertContentEquals(byteArrayOf(7), output.readByteArray())
            vfs.delete(relativePath)
            assertFalse(vfs.exists(absolutePath))
        }
    }

    @Test
    fun directoryLookupNormalizesDotSegments() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val path = Path("parent") / "child"
            vfs.createDirectories(path)
            assertTrue(vfs.exists(Path("parent") / "unused" / ".." / "child"))
            assertTrue(assertNotNull(vfs.metadataOrNull(Path("parent") / "." / "child")).isDirectory)
        }
    }

    @Test
    fun missingPathsHaveNoMetadataOrEntries() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val path = Path("missing") / "child"
            assertFalse(vfs.exists(path))
            assertNull(vfs.metadataOrNull(path))
            assertTrue(vfs.list(path).isEmpty())
        }
    }

    @Test
    fun sourceForMissingFileFailsWithoutCreatingIt() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val path = Path("missing") / "file.bin"
            assertFailsWith<Exception> { vfs.source(path) }
            assertFalse(vfs.exists(path))
            assertFalse(vfs.exists(Path("missing")))
        }
    }

    @Test
    fun sinkCreatesParentsAndFileMetadata() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val path = Path("parent") / "file.bin"
            val data = Buffer().apply { write(byteArrayOf(1, 2, 3)) }
            vfs.sink(path).use { it.write(data, 3) }
            val metadata = assertNotNull(vfs.metadataOrNull(path))
            assertTrue(metadata.isRegularFile)
            assertFalse(metadata.isDirectory)
            assertEquals(3L, metadata.size)
            assertTrue(assertNotNull(vfs.metadataOrNull(Path("parent"))).isDirectory)
        }
    }

    @Test
    fun appendPreservesExistingBytes() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val path = Path("file.bin")
            vfs.sink(path).use { it.write(Buffer().apply { writeByte(1) }, 1) }
            vfs.sink(path, append = true).use { it.write(Buffer().apply { writeByte(2) }, 1) }
            val output = Buffer()
            vfs.source(path).use { assertEquals(2L, it.readAtMostTo(output, 2)) }
            assertContentEquals(byteArrayOf(1, 2), output.readByteArray())
        }
    }

    @Test
    fun openingSinkWithoutAppendTruncatesFile() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val path = Path("file.bin")
            vfs.sink(path).use { it.write(Buffer().apply { write(byteArrayOf(1, 2, 3)) }, 3) }
            vfs.sink(path, append = false).use {
                assertEquals(0L, assertNotNull(vfs.metadataOrNull(path)).size)
                it.write(Buffer().apply { writeByte(9) }, 1)
            }
            val output = Buffer()
            vfs.source(path).use { assertEquals(1L, it.readAtMostTo(output, 3)) }
            assertContentEquals(byteArrayOf(9), output.readByteArray())
        }
    }

    @Test
    fun moveTransfersContentsAndRemovesOldPath() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val oldPath = Path("old") / "file.bin"
            val newPath = Path("new") / "moved.bin"
            vfs.sink(oldPath).use { it.write(Buffer().apply { write(byteArrayOf(1, 2, 3)) }, 3) }
            vfs.move(oldPath, newPath)
            assertFalse(vfs.exists(oldPath))
            assertEquals(3L, assertNotNull(vfs.metadataOrNull(newPath)).size)
            val output = Buffer()
            vfs.source(newPath).use { assertEquals(3L, it.readAtMostTo(output, 3)) }
            assertContentEquals(byteArrayOf(1, 2, 3), output.readByteArray())
        }
    }

    @Test
    fun moveToSamePathPreservesFile() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val path = Path("file.bin")
            vfs.sink(path).use { it.write(Buffer().apply { writeByte(7) }, 1) }
            vfs.move(path, path)
            val output = Buffer()
            vfs.source(path).use { assertEquals(1L, it.readAtMostTo(output, 1)) }
            assertContentEquals(byteArrayOf(7), output.readByteArray())
        }
    }

    @Test
    fun deletingDirectoryRemovesDescendantsButPreservesSiblings() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val directory = Path("parent") / "child"
            val file = directory / "file.bin"
            val sibling = Path("parent") / "sibling.bin"
            vfs.sink(file).use {}
            vfs.sink(sibling).use {}
            vfs.delete(directory)
            assertFalse(vfs.exists(directory))
            assertFalse(vfs.exists(file))
            assertEquals(listOf(sibling), vfs.list(Path("parent")))
        }
    }

    @Test
    fun deleteMissingPathIsOptional() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val path = Path("missing") / "file.bin"
            vfs.delete(path, mustExist = false)
            assertFailsWith<IllegalStateException> { vfs.delete(path, mustExist = true) }
            assertFalse(vfs.exists(Path("missing")))
        }
    }

    @Test
    fun deleteMissingFileInExistingDirectoryFailsWhenRequired() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            vfs.createDirectories(Path("parent"))
            assertFailsWith<IllegalStateException> {
                vfs.delete(Path("parent") / "missing.bin", mustExist = true)
            }
            vfs.delete(Path("parent") / "missing.bin", mustExist = false)
            assertTrue(vfs.exists(Path("parent")))
        }
    }

    @Test
    fun listReturnsOnlyImmediateChildren() = runTest {
        AsyncVirtualFileSystem().use { vfs ->
            val parent = Path("parent")
            val child = parent / "child"
            val file = parent / "file.bin"
            vfs.sink(child / "nested.bin").use {}
            vfs.sink(file).use {}
            assertEquals(setOf(child, file), vfs.list(parent).toSet())
            assertTrue(vfs.list(file).isEmpty())
        }
    }

    @Test
    fun closeClearsFilesAndDirectoriesAndIsIdempotent() = runTest {
        val vfs = AsyncVirtualFileSystem()
        val path = Path("parent") / "file.bin"
        vfs.sink(path).use { it.write(Buffer().apply { writeByte(1) }, 1) }
        vfs.close()
        vfs.close()
        assertFalse(vfs.exists(path))
        assertFalse(vfs.exists(Path("parent")))
        assertTrue(vfs.list(root).isEmpty())
    }
}