// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Lets small class files share the outer AAR's compression window. */
@CacheableTask
abstract class PackageClassArchive : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val original: RegularFileProperty

    @get:OutputFile
    abstract val packaged: RegularFileProperty

    @TaskAction
    fun pack() {
        val sourceJar = temporaryDir.resolve("original.jar")
        val packedJar = temporaryDir.resolve("packed.jar")
        ZipFile(original.get().asFile).use { archive ->
            val classes = requireNotNull(archive.getEntry("classes.jar"))
            archive.getInputStream(classes).use { input ->
                sourceJar.outputStream().use { input.copyTo(it) }
            }
            ZipFile(sourceJar).use { jar -> repack(jar, packedJar) }
            repack(archive, packaged.get().asFile, packedJar)
        }
    }

    private fun repack(
        source: ZipFile,
        destination: File,
        replacement: File? = null,
    ) {
        ZipOutputStream(destination.outputStream().buffered()).use { output ->
            for (entry in source.entries()) {
                writeEntry(source, output, entry, replacement)
            }
        }
    }

    private fun writeEntry(
        source: ZipFile,
        output: ZipOutputStream,
        entry: ZipEntry,
        replacement: File?,
    ) {
        // Copy timestamps and permissions. Larger entries stay compressed to
        // bound the size of the JAR extracted by Android build tools.
        val copy = ZipEntry(entry)
        if (replacement == null && entry.size <= STORE_LIMIT) {
            copy.method = ZipEntry.STORED
            copy.compressedSize = entry.size
        } else {
            copy.method = ZipEntry.DEFLATED
            copy.compressedSize = -1L
        }
        output.putNextEntry(copy)
        if (replacement != null && entry.name == "classes.jar") {
            replacement.inputStream().use { it.copyTo(output) }
        } else {
            source.getInputStream(entry).use { it.copyTo(output) }
        }
        output.closeEntry()
    }

    private companion object {
        const val STORE_LIMIT = 8 * 1024L
    }
}
