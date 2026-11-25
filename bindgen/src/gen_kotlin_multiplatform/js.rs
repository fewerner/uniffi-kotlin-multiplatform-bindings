//! Converting FFI values between the JS bindings and the wasm player.
//!
//! The JS bindings keep the Kotlin FFI types the other platforms use (`Long` handles,
//! `RustBufferByValue`, `UniffiRustCallStatus`, ...), so the shared templates work unchanged. Only
//! the calls into the player convert them to the JS values it takes and returns: `BigInt`s for
//! 64-bit integers and handles, `Uint8Array`s for buffers, plain objects for structs.

use anyhow::{bail, Result};
use uniffi_bindgen::interface::{FfiCallbackFunction, FfiType};

use super::player::player_callback_signature;

/// An expression that converts the Kotlin value `expr` to the JS value the player takes.
pub fn lower(ffi_type: &FfiType, expr: &str) -> String {
    match ffi_type {
        FfiType::Int8
        | FfiType::UInt8
        | FfiType::Int16
        | FfiType::UInt16
        | FfiType::Int32
        | FfiType::UInt32
        | FfiType::Float32
        | FfiType::Float64
        | FfiType::ForeignBytes
        | FfiType::Callback(_) => expr.to_owned(),
        FfiType::Int64 | FfiType::UInt64 | FfiType::Handle => format!("{expr}.uniffiToBigInt()"),
        FfiType::RustBuffer(_) => format!("{expr}.uniffiToUint8Array()"),
        FfiType::RustCallStatus => format!("{expr}.jsObject"),
        FfiType::Struct(_) | FfiType::Reference(_) | FfiType::MutReference(_) => {
            format!("{expr}.uniffiToJs()")
        }
        FfiType::VoidPointer => format!("{expr}.value.toInt()"),
    }
}

/// An expression that converts the JS value `expr` the player returned to its Kotlin type.
pub fn lift(ffi_type: Option<&FfiType>, expr: &str) -> Result<String> {
    let helper = match ffi_type {
        None => return Ok(expr.to_owned()),
        Some(FfiType::Int8 | FfiType::UInt8) => "uniffiJsToByte",
        Some(FfiType::Int16 | FfiType::UInt16) => "uniffiJsToShort",
        Some(FfiType::Int32 | FfiType::UInt32) => "uniffiJsToInt",
        Some(FfiType::Int64 | FfiType::UInt64 | FfiType::Handle) => "uniffiJsToLong",
        Some(FfiType::Float32) => "uniffiJsToFloat",
        Some(FfiType::Float64) => "uniffiJsToDouble",
        Some(FfiType::RustBuffer(_)) => "uniffiJsToRustBuffer",
        Some(FfiType::VoidPointer) => "uniffiJsToPointer",
        // UniFFI's exports only return scalars, handles and buffers.
        Some(other) => bail!("no JS lifting for an FFI return of {other:?}"),
    };
    Ok(format!("{helper}({expr})"))
}

/// The Kotlin type of a JS value the player passes into a callback, or expects back from one.
fn js_value_type(ffi_type: &FfiType) -> &'static str {
    match ffi_type {
        FfiType::Int8 | FfiType::UInt8 => "Byte",
        FfiType::Int16 | FfiType::UInt16 => "Short",
        FfiType::Int32 | FfiType::UInt32 | FfiType::VoidPointer => "Int",
        FfiType::Float32 => "Float",
        FfiType::Float64 => "Double",
        FfiType::Int64 | FfiType::UInt64 | FfiType::Handle => "kotlin.js.JsBigInt",
        FfiType::RustBuffer(_) | FfiType::ForeignBytes => "org.khronos.webgl.Uint8Array",
        // Callbacks arrive as functions and structs as plain objects; their shapes are in the
        // signature table, not in Kotlin's type system.
        FfiType::Callback(_)
        | FfiType::Struct(_)
        | FfiType::Reference(_)
        | FfiType::MutReference(_)
        | FfiType::RustCallStatus => "dynamic",
    }
}

/// The parameters of the Kotlin lambda the player calls for `callback`, typed as the JS values it
/// passes: `` `uniffiHandle`: kotlin.js.JsBigInt, `message`: org.khronos.webgl.Uint8Array ``.
///
/// The names are the FFI argument names, as the shared templates name them. The out argument the
/// player strips is left out, and so is the call status, which the player adds itself.
pub fn callback_params(callback: &FfiCallbackFunction) -> String {
    let args = callback.arguments();
    let count = player_callback_signature(callback).args.len();
    args.iter()
        .take(count)
        .map(|a| {
            format!(
                "{}: {}",
                super::KotlinCodeOracle.var_name(a.name()),
                js_value_type(&a.type_())
            )
        })
        .collect::<Vec<_>>()
        .join(", ")
}

/// The Kotlin function type of the JS function the player calls for `callback`.
///
/// A callback with a call status returns the player's result object: `{ pointee: value }` on
/// success, or the status with a nonzero `code`.
pub fn callback_type(callback: &FfiCallbackFunction) -> String {
    let signature = player_callback_signature(callback);
    let args = signature
        .args
        .iter()
        .map(js_value_type)
        .collect::<Vec<_>>()
        .join(", ");
    let ret = if callback.has_rust_call_status_arg() {
        "dynamic"
    } else {
        signature.ret.as_ref().map(js_value_type).unwrap_or("Unit")
    };
    format!("({args}) -> {ret}")
}

#[cfg(test)]
mod test {
    use super::*;

    #[test]
    fn sixty_four_bit_values_cross_as_big_ints() {
        assert_eq!(lower(&FfiType::Handle, "h"), "h.uniffiToBigInt()");
        assert_eq!(lower(&FfiType::UInt64, "n"), "n.uniffiToBigInt()");
        assert_eq!(
            lift(Some(&FfiType::Int64), "r").unwrap(),
            "uniffiJsToLong(r)"
        );
    }

    #[test]
    fn buffers_cross_as_byte_arrays() {
        assert_eq!(
            lower(&FfiType::RustBuffer(None), "b"),
            "b.uniffiToUint8Array()"
        );
        assert_eq!(
            lift(Some(&FfiType::RustBuffer(None)), "r").unwrap(),
            "uniffiJsToRustBuffer(r)"
        );
    }

    #[test]
    fn statuses_cross_as_the_players_object() {
        assert_eq!(lower(&FfiType::RustCallStatus, "s"), "s.jsObject");
    }

    #[test]
    fn functions_without_a_return_value_need_no_lifting() {
        assert_eq!(lift(None, "call()").unwrap(), "call()");
    }

    fn callback(udl: &str, name: &str) -> FfiCallbackFunction {
        use uniffi_bindgen::interface::{ComponentInterface, FfiDefinition};
        let mut ci = ComponentInterface::from_webidl(udl, "probe").unwrap();
        ci.derive_ffi_funcs().unwrap();
        let found = ci
            .ffi_definitions()
            .find_map(|d| match d {
                FfiDefinition::CallbackFunction(c) if c.name() == name => Some(c),
                _ => None,
            })
            .unwrap();
        found
    }

    #[test]
    fn vtable_methods_take_js_values_and_return_the_players_result() {
        let udl = "namespace probe {}; callback interface Logger { void log(string message); };";
        assert_eq!(
            callback_type(&callback(udl, "CallbackInterfaceLoggerMethod0")),
            "(kotlin.js.JsBigInt, org.khronos.webgl.Uint8Array) -> dynamic"
        );
        assert_eq!(
            callback_type(&callback(udl, "CallbackInterfaceClone")),
            "(kotlin.js.JsBigInt) -> kotlin.js.JsBigInt"
        );
    }

    #[test]
    fn struct_returns_are_rejected() {
        assert!(lift(Some(&FfiType::Struct("S".to_owned())), "r").is_err());
    }
}
