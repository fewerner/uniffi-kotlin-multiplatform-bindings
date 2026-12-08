{%- call kt::docstring_value(ci.namespace_docstring(), 0) %}{% endcall %}

@file:Suppress(
    "NAME_SHADOWING",
    "INCOMPATIBLE_MATCHING",
    "RemoveRedundantBackticks",
    "KotlinRedundantDiagnosticSuppress",
    "UnusedImport",
    "unused",
    "RemoveRedundantQualifierName",
    "UnnecessaryOptInAnnotation"
)
@file:OptIn(kotlin.time.ExperimentalTime::class, kotlin.js.ExperimentalWasmJsInterop::class)

package {{ config.package_name() }}

// Helper code that doesn't depend on this crate comes from the `dev.oxikt.runtime` package.
// It must match the version of the generator that produced this file.

import dev.oxikt.runtime.*

import kotlin.coroutines.resume
{%- if config.async_delivery() %}
import kotlinx.coroutines.await
{%- endif %}

{%- for req in self.imports() %}
{{ req.render() }}
{%- endfor %}

// Contains loading, initialization code,
// and the FFI function declarations, called through the wasm player.
{% include "NamespaceLibraryTemplate.kt" %}

// Public interface members begin here.
{{ type_helper_code }}
{%- if config.async_delivery() %}

/**
 * Opens {{ config.cdylib_name() }}.wasm in a dedicated worker, and has these bindings call it there.
 *
 * Call it before anything else in the library. Calling it again waits for the same worker. The
 * `.wasm` and the worker script are looked up next to the module these bindings are compiled
 * into, where the OxiKT Gradle plugin puts them.
 */
suspend fun startWasmWorker() {
    uniffiStartWasmWorker(
        "{{ config.cdylib_name() }}",
        js("new URL('./{{ config.cdylib_name() }}.wasm', import.meta.url)"),
    ) {
        js("new Worker(new URL('./{{ config.cdylib_name() }}-worker.mjs', import.meta.url), { type: 'module' })")
    }
}
{%- endif %}

{% import "macros.kt" as kt %}

{%- for func in ci.function_definitions() %}
{%- include "generic/ffi/TopLevelFunctionTemplate.kt" %}
{%- endfor %}
