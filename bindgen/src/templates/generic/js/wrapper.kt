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

{% import "macros.kt" as kt %}

{%- for func in ci.function_definitions() %}
{%- include "generic/ffi/TopLevelFunctionTemplate.kt" %}
{%- endfor %}
