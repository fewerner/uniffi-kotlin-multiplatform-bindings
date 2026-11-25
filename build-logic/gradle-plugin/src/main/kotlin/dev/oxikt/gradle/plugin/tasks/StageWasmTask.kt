package dev.oxikt.gradle.plugin.tasks

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Prepares the crate's `.wasm` for the wasm player with the bindgen's `--stage-wasm`: the player
 * needs the module's function table exported, which the linker doesn't do by default, and a crate
 * using wasm-bindgen needs its imports rewritten, which leaves JS glue next to the `.wasm`.
 */
@CacheableTask
abstract class StageWasmTask : DefaultTask() {
    @get:Internal
    abstract val bindgen: RegularFileProperty

    /** Changes whenever the bindgen is reinstalled, see [InstallBindgenTask]. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val bindgenReadyFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val wasmFile: RegularFileProperty

    /** Where the `.wasm` is staged, with the wasm-bindgen glue next to it if the crate needs it. */
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    /** The staged `.wasm`, in [outputDirectory]. */
    @get:Internal
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun stage() {
        val command = listOf(
            bindgen.get().asFile.path,
            "--stage-wasm",
            outputFile.get().asFile.path,
            wasmFile.get().asFile.path,
        )
        outputFile.get().asFile.parentFile.mkdirs()
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            throw GradleException("Failed to stage ${wasmFile.get().asFile} with exit code $exitCode:\n$output")
        }
    }
}
