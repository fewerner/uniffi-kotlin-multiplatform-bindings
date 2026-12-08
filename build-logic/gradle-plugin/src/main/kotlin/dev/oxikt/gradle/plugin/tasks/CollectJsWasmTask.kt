package dev.oxikt.gradle.plugin.tasks

import org.gradle.api.DefaultTask
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import javax.inject.Inject

/**
 * Puts the files that the Kotlin/JS bindings of a compilation's dependencies load into one
 * directory. Each library has its own `.wasm`, worker and so on, see [AssembleJsWasmTask].
 *
 * A dependency in the same build hands over its assembled directory. A published one comes as
 * the `-wasm` zip next to its klib, which is unpacked.
 */
@CacheableTask
abstract class CollectJsWasmTask : DefaultTask() {
    /** The assembled directories and zips of the dependencies. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val libraries: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Inject
    abstract val fileSystem: FileSystemOperations

    @get:Inject
    abstract val archives: ArchiveOperations

    @TaskAction
    fun collect() {
        val libraries = libraries.files
        fileSystem.sync { spec ->
            spec.into(outputDirectory)
            for (library in libraries) {
                if (library.isDirectory) spec.from(library) else spec.from(archives.zipTree(library))
            }
        }
    }
}
