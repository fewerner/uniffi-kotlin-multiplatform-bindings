{%- let trait_impl=format!("uniffiCallbackInterface{}", name) %}

// The vtable Rust calls Kotlin implementations through. Each method is the JS function the wasm
// player calls, with the arguments it passes as JS values. They are created once, so the player
// builds one trampoline each.
internal object {{ trait_impl }} {
    {%- for (ffi_callback, meth) in vtable_methods.iter() %}
    internal val {{ meth.name()|var_name }}: {{ ffi_callback.name()|ffi_callback_name }} = { {{ ffi_callback|js_callback_params }} ->
        val uniffiObj = {{ ffi_converter_name }}.handleMap.get(uniffiHandle.uniffiToLong())
        val makeCall = {% if meth.is_async() %}suspend {% endif %}{ ->
            uniffiObj.{{ meth.name()|fn_name() }}(
                {%- for arg in meth.arguments() %}
                {{ arg|lift_fn_for_arg }}({{ arg|js_lift_arg(arg.name()|var_name) }}),
                {%- endfor %}
            )
        }
        {%- if !meth.is_async() %}
        val uniffiCallStatus = UniffiRustCallStatus()
        var uniffiReturn: dynamic = undefined

        {%- match meth.return_type() %}
        {%- when Some(return_type) %}
        val writeReturn = { value: {{ return_type|type_name(ci) }} -> uniffiReturn = {{ return_type|js_lower_value("{}(value)"|format(return_type|lower_fn)) }} }
        {%- when None %}
        val writeReturn = { _: Unit -> Unit }
        {%- endmatch %}

        {%- match meth.throws_type() %}
        {%- when None %}
        uniffiTraitInterfaceCall(uniffiCallStatus, makeCall, writeReturn)
        {%- when Some(error_type) %}
        uniffiTraitInterfaceCallWithError(
            uniffiCallStatus,
            makeCall,
            writeReturn,
            { e: {{error_type|type_name(ci) }} -> {{ error_type|lower_fn }}(e) }
        )
        {%- endmatch %}
        uniffiJsResult(uniffiCallStatus, uniffiReturn)

        {%- else %}
        // Rust passes the function to complete the future with, which takes a plain object with
        // the result and its call status.
        val uniffiHandleSuccess = { {% if meth.return_type().is_some() %}returnValue{% else %}_{% endif %}: {% match meth.return_type() %}{%- when Some(return_type) %}{{ return_type|type_name(ci) }}{%- when None %}Unit{% endmatch %} ->
            val uniffiResult: dynamic = js("({})")
            {%- match meth.return_type() %}
            {%- when Some(return_type) %}
            uniffiResult.return_value = {{ return_type|js_lower_value("{}(returnValue)"|format(return_type|lower_fn)) }}
            {%- when None %}
            {%- endmatch %}
            uniffiResult.call_status = UniffiRustCallStatus().jsObject
            uniffiFutureCallback(uniffiCallbackData, uniffiResult)
            Unit
        }
        val uniffiHandleError = { callStatus: UniffiRustCallStatusByValue ->
            val uniffiResult: dynamic = js("({})")
            {%- match meth.return_type() %}
            {%- when Some(return_type) %}
            uniffiResult.return_value = {{ return_type|js_default_value }}
            {%- when None %}
            {%- endmatch %}
            uniffiResult.call_status = callStatus.jsObject
            uniffiFutureCallback(uniffiCallbackData, uniffiResult)
            Unit
        }

        {%- match meth.throws_type() %}
        {%- when None %}
        uniffiTraitInterfaceCallAsync(
            makeCall,
            uniffiHandleSuccess,
            uniffiHandleError
        ).uniffiToJs()
        {%- when Some(error_type) %}
        uniffiTraitInterfaceCallAsyncWithError(
            makeCall,
            uniffiHandleSuccess,
            uniffiHandleError,
            { e: {{error_type|type_name(ci) }} -> {{ error_type|lower_fn }}(e) }
        ).uniffiToJs()
        {%- endmatch %}
        {%- endif %}
    }
    {%- endfor %}

    internal val uniffiFree: UniffiCallbackInterfaceFree = { handle ->
        {{ ffi_converter_name }}.handleMap.remove(handle.uniffiToLong())
        Unit
    }

    internal val uniffiClone: UniffiCallbackInterfaceClone = { handle ->
        {{ ffi_converter_name }}.handleMap.clone(handle.uniffiToLong()).uniffiToBigInt()
    }

    internal val vtable = {{ vtable|ffi_type_name(ci) }}(
        uniffiFree,
        uniffiClone,
        {%- for (ffi_callback, meth) in vtable_methods.iter() %}
        {{ meth.name()|var_name() }},
        {%- endfor %}
    )

    internal fun register(lib: UniffiLib) {
        lib.{{ ffi_init_callback.name() }}(vtable)
    }
}
