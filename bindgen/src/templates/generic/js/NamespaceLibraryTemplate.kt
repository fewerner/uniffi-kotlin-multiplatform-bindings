// Define FFI callback types
//
// Callbacks are the JS functions the wasm player calls, and structs cross it as plain JS objects.
{% let ffi_definitions = self.ffi_definitions_no_builtins() %}

{%- for def in ffi_definitions %}
{%- match def %}
{%- when FfiDefinition::CallbackFunction(callback) %}
internal typealias {{ callback.name()|ffi_callback_name }} = {{ callback|js_callback_type }}
{%- when FfiDefinition::Struct(ffi_struct) %}
internal class {{ ffi_struct.name()|ffi_struct_name }}Struct(
    {%- for field in ffi_struct.fields() %}
    internal var {{ field.name()|var_name }}: {{ field.type_().borrow()|ffi_type_name_for_ffi_struct(ci) }} = {{ field.type_()|ffi_default_value }},
    {%- endfor %}
) {
    /** This struct as the JS object the player reads. */
    internal fun uniffiToJs(): dynamic {
        val obj: dynamic = js("({})")
        {%- for field in ffi_struct.fields() %}
        obj["{{ field.name() }}"] = {{ field.type_().borrow()|js_lower("this.{}"|format(field.name()|var_name)) }}
        {%- endfor %}
        return obj
    }
}

internal typealias {{ ffi_struct.name()|ffi_struct_name }} = {{ ffi_struct.name()|ffi_struct_name }}Struct

{%- when FfiDefinition::Function(_) %}
{# functions are handled below #}
{%- endmatch %}
{%- endfor %}

// The player's description of this namespace's exports, which it builds the calls below from.
private const val UNIFFI_PLAYER_DEFINITIONS: String = """{{ self.js_player_definitions()? }}"""

internal interface UniffiLib {
    companion object {
        {%- if config.async_delivery() %}
        internal val INSTANCE: UniffiLib by lazy {
            UniffiLibInstance(
                uniffiRegisterWasm("{{ ci.namespace() }}", "{{ config.cdylib_name() }}", UNIFFI_PLAYER_DEFINITIONS, asyncDelivery = true)
            ).also { lib: UniffiLib ->
                {% for init_fn in self.initialization_fns() -%}
                {{ init_fn }}
                {% endfor -%}
            }
        }

        // The library answers from a worker, so the checks can't run as it loads. The first call
        // waits for them instead.
        private val CHECKED = UniffiOnce {
            INSTANCE.also { lib: UniffiLib ->
                uniffiCheckContractApiVersion(lib)
                {%- if !config.omit_checksums() %}
                uniffiCheckApiChecksums(lib)
                {%- endif %}
            }
        }

        /** The library, once it has passed the checks. */
        internal suspend fun ready(): UniffiLib = CHECKED.await()
        {%- else %}
        internal val INSTANCE: UniffiLib by lazy {
            UniffiLibInstance(
                uniffiRegisterWasm("{{ ci.namespace() }}", "{{ config.cdylib_name() }}", UNIFFI_PLAYER_DEFINITIONS)
            ).also { lib: UniffiLib ->
                uniffiCheckContractApiVersion(lib)
                {%- if !config.omit_checksums() %}
                uniffiCheckApiChecksums(lib)
                {%- endif %}
                {% for init_fn in self.initialization_fns() -%}
                {{ init_fn }}
                {% endfor -%}
            }
        }
        {%- endif %}
        {% if ci.contains_object_types() %}
        // The Cleaner for the whole library
        internal val CLEANER: UniffiCleaner by lazy {
            UniffiCleaner.create()
        }
        {%- endif %}
    }

    {% for func in self.js_ffi_functions() -%}
    fun {{ func.name() }}(
        {%- call kt::arg_list_ffi_decl_for_ffi_function(func) %}{% endcall %}
        {%- if self.js_is_async_entry(func) %}uniffiCallStatus: UniffiRustCallStatus, uniffiSignal: dynamic{% endif %}
    ): {{ self.js_return_type(func) }}
    {% endfor %}
}

// `raw` holds the player's callables, keyed by symbol name.
internal class UniffiLibInstance(private val raw: dynamic) : UniffiLib {
    {% for func in self.js_ffi_functions() -%}
    override fun {{ func.name() }}(
        {%- call kt::arg_list_ffi_decl_for_ffi_function(func) %}{% endcall %}
        {%- if self.js_is_async_entry(func) %}uniffiCallStatus: UniffiRustCallStatus, uniffiSignal: dynamic{% endif %}
    ): {{ self.js_return_type(func) }} =
        {{ self.js_ffi_call(func)? }}

    {% endfor %}
}

private {% if config.async_delivery() %}suspend {% endif %}fun uniffiCheckContractApiVersion(lib: UniffiLib) {
    // Get the bindings contract version from our ComponentInterface
    val bindings_contract_version = {{ ci.uniffi_contract_version() }}
    // Get the scaffolding contract version by calling the into the dylib
    val scaffolding_contract_version = lib.{{ ci.ffi_uniffi_contract_version().name() }}(){% if config.async_delivery() %}.await(){% endif %}
    if (bindings_contract_version != scaffolding_contract_version) {
        throw RuntimeException("UniFFI contract version mismatch: try cleaning and rebuilding your project")
    }
}
{% if !config.omit_checksums() %}
@Suppress("UNUSED_PARAMETER")
private {% if config.async_delivery() %}suspend {% endif %}fun uniffiCheckApiChecksums(lib: UniffiLib) {
    {%- for (name, expected_checksum) in ci.iter_checksums() %}
    if (lib.{{ name }}(){% if config.async_delivery() %}.await(){% endif %} != {{ expected_checksum }}.toShort()) {
        throw RuntimeException("UniFFI API checksum mismatch: try cleaning and rebuilding your project")
    }
    {%- endfor %}
}
{%- endif %}

/**
 * Force this namespace's library initialisation, registering its callback interface
 * vtables with Rust. Generated bindings for a crate that uses one of our types call
 * this from their own `UniffiLib` initialiser, so that Rust can never reach an
 * unregistered vtable (upstream #2343). Public because the caller is in another module.
 *
 * @suppress
 */
public fun uniffiEnsureInitialized() {
    UniffiLib.INSTANCE
}
