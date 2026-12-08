package dev.oxikt.gradle.plugin

import dev.oxikt.gradle.plugin.tasks.CollectJsWasmTask
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.attributes.AttributeContainer
import org.gradle.api.attributes.Usage
import org.gradle.api.file.FileCollection
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.targets.js.ir.KotlinJsIrCompilation
import org.jetbrains.kotlin.gradle.targets.js.ir.KotlinJsIrTarget

/**
 * Puts the `.wasm`s and workers of a project's Kotlin/JS dependencies with Rust bindings next to
 * the project's compiled JS, where the bindings look for them.
 *
 * Kotlin/JS writes each output as one flat directory of modules: the test bundle's input, the
 * executable's, the library's npm package. The bindings find their files relative to their own
 * module, and webpack resolves those URLs as it bundles. So every output gets the files of every
 * library it contains, direct dependency or not.
 *
 * A project with Rust bindings of its own gets this from the main plugin. A project that only uses
 * libraries with Rust bindings applies `dev.oxikt.wasm-consumer`.
 */
class JsWasmConsumerPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        project.pluginManager.withPlugin(Plugins.KMP_PLUGIN) {
            val kotlin = project.extensions.getByType(KotlinMultiplatformExtension::class.java)
            kotlin.targets.withType(KotlinJsIrTarget::class.java).configureEach { target ->
                // Each compilation has its own binaries: the test executable isn't among the target's.
                target.compilations.configureEach { compilation ->
                    val collect = project.registerCollectTask(compilation)
                    compilation.binaries.configureEach { binary ->
                        binary.linkSyncTask.configure { sync -> sync.from.from(collect.flatMap { it.outputDirectory }) }
                    }
                }
            }
        }
    }

    private fun Project.registerCollectTask(compilation: KotlinJsIrCompilation): TaskProvider<CollectJsWasmTask> {
        val runtimeClasspath = configurations.getByName(compilation.runtimeDependencyConfigurationName)
        return tasks.register(collectTaskName(compilation), CollectJsWasmTask::class.java) { task ->
            task.description = "Collects the .wasm files and workers of the dependencies of $compilation."
            task.libraries.from(projectLibraries(runtimeClasspath), publishedLibraries(compilation, runtimeClasspath))
            task.outputDirectory.convention(layout.buildDirectory.dir("uniffi/jsWasmDependencies/${compilation.target.name}/${compilation.name}"))
        }
    }

    /** The assembled directories of the dependencies in this build, see [Usages.JS_WASM]. */
    private fun Project.projectLibraries(runtimeClasspath: Configuration): FileCollection =
        runtimeClasspath.incoming.artifactView { view ->
            view.withVariantReselection()
            view.lenient(true)
            view.componentFilter { it is ProjectComponentIdentifier }
            view.attributes { attributes ->
                attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage::class.java, Usages.JS_WASM))
            }
        }.files

    /**
     * The `-wasm` zips of the published dependencies.
     *
     * The zip is an extra artifact of the target's publication, which Gradle's module metadata
     * doesn't list. So each Kotlin/JS module the compilation depends on is asked for one, and
     * those without one are skipped.
     */
    private fun Project.publishedLibraries(compilation: KotlinJsIrCompilation, runtimeClasspath: Configuration): FileCollection {
        val zips = configurations.create("${compilation.runtimeDependencyConfigurationName}UniffiWasm") { configuration ->
            configuration.description = "The -wasm zips of the published dependencies of $compilation."
            configuration.isCanBeConsumed = false
            configuration.isTransitive = false
            configuration.withDependencies { dependencies ->
                runtimeClasspath.incoming.resolutionResult.allComponents
                    .filter { component -> component.variants.any { it.attributes.isKotlinJs() } }
                    .mapNotNull { it.id as? ModuleComponentIdentifier }
                    .forEach { id -> dependencies.add(project.dependencies.create("${id.group}:${id.module}:${id.version}:wasm@zip")) }
            }
        }
        return zips.incoming.artifactView { it.lenient(true) }.files
    }

    companion object {
        // Read by name: modules from a repository have it as a string, those in the build as KGP's type.
        private fun AttributeContainer.isKotlinJs(): Boolean {
            val key = keySet().find { it.name == "org.jetbrains.kotlin.platform.type" } ?: return false
            return getAttribute(key).toString() == "js"
        }

        private fun collectTaskName(compilation: KotlinJsIrCompilation): String =
            "collect${compilation.target.name.capitalized()}${compilation.name.capitalized()}UniffiWasm"

        private fun String.capitalized() = replaceFirstChar { it.uppercaseChar() }
    }
}
