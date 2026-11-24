//! The signature table of uniffi-bindgen-react-native's wasm player.
//!
//! The player calls a crate's C ABI without code generated for that crate: it builds a callable
//! for each export from a description of its arguments and return type. This renders that
//! description for the JS bindings, in the format of the player's `ModuleDefinitions`.

use std::collections::HashMap;

use anyhow::Result;
use serde_json::{json, Map, Value};
use uniffi_bindgen::interface::{
    Callable, ComponentInterface, Constructor, FfiCallbackFunction, FfiDefinition, FfiFunction,
    FfiStruct, FfiType, Method,
};

/// The names of the arguments UniFFI's vtable methods return through.
const OUT_RETURN_ARGUMENTS: &[&str] = &["uniffi_out_return", "uniffi_out_dropped_callback"];

/// The signature table for `ci`, as JSON.
///
/// Only the callbacks and structs the functions reach are listed. UniFFI defines every builtin
/// whether a crate uses it or not, and the player lays out each listed struct at registration,
/// failing on field types it doesn't support (such as `Int16`) even if no call ever needs them.
pub fn player_definitions(ci: &ComponentInterface) -> Result<String> {
    let async_entries = async_entries(ci);
    let mut functions = Map::new();
    let mut all_callbacks = HashMap::new();
    let mut all_structs = HashMap::new();
    // The types the functions use, to follow to the callbacks and structs they reach.
    let mut pending: Vec<FfiType> = Vec::new();

    for definition in ci.ffi_definitions() {
        match definition {
            FfiDefinition::Function(function) => {
                if is_rust_buffer_function(ci, &function) {
                    continue;
                }
                pending.extend(function.arguments().iter().map(|a| a.type_()));
                pending.extend(function.return_type().cloned());
                let async_entry = async_entries.get(function.name());
                functions.insert(function.name().to_owned(), function_def(&function, async_entry));
            }
            FfiDefinition::CallbackFunction(callback) => {
                all_callbacks.insert(callback.name().to_owned(), callback);
            }
            FfiDefinition::Struct(ffi_struct) => {
                all_structs.insert(ffi_struct.name().to_owned(), ffi_struct);
            }
        }
    }

    // Follow the `Callback` and `Struct` references out of the functions, then out of whatever
    // those reach, until nothing new turns up.
    let mut callbacks = Map::new();
    let mut structs = Map::new();
    while let Some(ffi_type) = pending.pop() {
        match ffi_type {
            FfiType::Callback(name) if !callbacks.contains_key(&name) => {
                if let Some(callback) = all_callbacks.get(&name) {
                    pending.extend(callback.arguments().iter().map(|a| a.type_()));
                    pending.extend(callback.return_type().cloned());
                    callbacks.insert(name, callback_def(callback));
                }
            }
            FfiType::Struct(name) if !structs.contains_key(&name) => {
                if let Some(ffi_struct) = all_structs.get(&name) {
                    pending.extend(ffi_struct.fields().iter().map(|f| f.type_()));
                    structs.insert(name, struct_def(ffi_struct));
                }
            }
            FfiType::Reference(inner) | FfiType::MutReference(inner) => pending.push(*inner),
            _ => {}
        }
    }

    let table = json!({
        "symbols": {
            "rustbuffer_alloc": ci.ffi_rustbuffer_alloc().name(),
            "rustbuffer_free": ci.ffi_rustbuffer_free().name(),
            "rustbuffer_from_bytes": ci.ffi_rustbuffer_from_bytes().name(),
        },
        "functions": functions,
        "callbacks": callbacks,
        "structs": structs,
    });
    Ok(serde_json::to_string(&table)?)
}

/// Whether `function` is one of the `rustbuffer_*` exports, which stay out of `functions`. The
/// player allocates in wasm memory through the `uniffi-runtime-wasm` helper crate instead, and
/// rejects `rustbuffer_from_bytes`'s `ForeignBytes`. Alloc, free and from_bytes are named in
/// `symbols`, reserve isn't in the table at all.
pub fn is_rust_buffer_function(ci: &ComponentInterface, function: &FfiFunction) -> bool {
    [
        ci.ffi_rustbuffer_alloc(),
        ci.ffi_rustbuffer_free(),
        ci.ffi_rustbuffer_from_bytes(),
        ci.ffi_rustbuffer_reserve(),
    ]
    .iter()
    .any(|f| f.name() == function.name())
}

/// The `rust_future_*` exports that drive the future an async function starts.
pub struct AsyncEntry {
    poll: String,
    cancel: String,
    complete: String,
    free: String,
    /// The FFI type of the completed value, `None` for `Void`.
    pub ret: Option<FfiType>,
}

/// The async functions, keyed by the name of the export that starts their future.
///
/// The player runs the poll loop for these: their entry starts the future, polls it until it is
/// ready, completes it into the call status, frees it, and resolves with the completed value. So a
/// call is one round trip to the player, however many polls the future needs.
pub fn async_entries(ci: &ComponentInterface) -> HashMap<String, AsyncEntry> {
    // `iter_callables` only covers functions and objects, not the methods of records and enums.
    let records = ci
        .record_definitions()
        .iter()
        .flat_map(|r| callables(r.constructors(), r.methods()));
    let enums = ci
        .enum_definitions()
        .iter()
        .flat_map(|e| callables(e.constructors(), e.methods()));
    ci.iter_callables()
        .chain(records)
        .chain(enums)
        .filter(|callable| callable.is_async())
        .map(|callable| {
            let ret = callable.return_type().map(FfiType::from);
            let entry = AsyncEntry {
                poll: callable.ffi_rust_future_poll(ci),
                cancel: callable.ffi_rust_future_cancel(ci),
                complete: callable.ffi_rust_future_complete(ci),
                free: callable.ffi_rust_future_free(ci),
                ret,
            };
            (callable.ffi_func().name().to_owned(), entry)
        })
        .collect()
}

fn callables<'a>(
    constructors: &'a [Constructor],
    methods: &'a [Method],
) -> impl Iterator<Item = &'a dyn Callable> {
    constructors
        .iter()
        .map(|c| c as &dyn Callable)
        .chain(methods.iter().map(|m| m as &dyn Callable))
}

fn function_def(function: &FfiFunction, async_entry: Option<&AsyncEntry>) -> Value {
    let mut def = json!({
        "args": function.arguments().iter().map(|a| type_desc(&a.type_())).collect::<Vec<_>>(),
        "ret": return_desc(function.return_type()),
        "hasRustCallStatus": function.has_rust_call_status_arg(),
    });
    if let Some(entry) = async_entry {
        def["async"] = json!({
            "poll": entry.poll,
            "cancel": entry.cancel,
            "complete": entry.complete,
            "free": entry.free,
            "ret": return_desc(entry.ret.as_ref()),
        });
    }
    def
}

/// A callback's signature as the player presents it to JS.
pub struct PlayerCallbackSignature {
    pub args: Vec<FfiType>,
    /// `None` for `Void`.
    pub ret: Option<FfiType>,
    pub out_return: bool,
}

/// UniFFI's vtable methods return through a trailing pointer argument. The player wants that
/// argument left out, its pointee as the return type, and `outReturn` set; it adds the pointer back
/// itself and writes the JS function's return value through it.
pub fn player_callback_signature(callback: &FfiCallbackFunction) -> PlayerCallbackSignature {
    let mut args: Vec<FfiType> = callback.arguments().iter().map(|a| a.type_()).collect();
    let out_return = callback
        .arguments()
        .last()
        .filter(|a| OUT_RETURN_ARGUMENTS.contains(&a.name()))
        .map(|a| a.type_());
    let ret = match &out_return {
        Some(FfiType::MutReference(inner)) => Some((**inner).clone()),
        // A method returning nothing still gets an out argument, as a `void *`.
        Some(_) => None,
        None => callback.return_type().cloned(),
    };
    if out_return.is_some() {
        args.pop();
    }
    PlayerCallbackSignature {
        args,
        ret,
        out_return: out_return.is_some(),
    }
}

fn callback_def(callback: &FfiCallbackFunction) -> Value {
    let signature = player_callback_signature(callback);
    let mut def = json!({
        "args": signature.args.iter().map(type_desc).collect::<Vec<_>>(),
        "ret": return_desc(signature.ret.as_ref()),
        "hasRustCallStatus": callback.has_rust_call_status_arg(),
    });
    if signature.out_return {
        def["outReturn"] = json!(true);
    }
    def
}

fn struct_def(ffi_struct: &FfiStruct) -> Value {
    ffi_struct
        .fields()
        .iter()
        .map(|f| json!({ "name": f.name(), "type": type_desc(&f.type_()) }))
        .collect()
}

fn return_desc(return_type: Option<&FfiType>) -> Value {
    return_type.map(type_desc).unwrap_or_else(void)
}

fn void() -> Value {
    json!({ "tag": "Void" })
}

fn type_desc(ffi_type: &FfiType) -> Value {
    let tag = |tag: &str| json!({ "tag": tag });
    match ffi_type {
        FfiType::UInt8 => tag("UInt8"),
        FfiType::Int8 => tag("Int8"),
        FfiType::UInt16 => tag("UInt16"),
        FfiType::Int16 => tag("Int16"),
        FfiType::UInt32 => tag("UInt32"),
        FfiType::Int32 => tag("Int32"),
        FfiType::UInt64 => tag("UInt64"),
        FfiType::Int64 => tag("Int64"),
        FfiType::Float32 => tag("Float32"),
        FfiType::Float64 => tag("Float64"),
        FfiType::Handle => tag("Handle"),
        FfiType::RustBuffer(_) => tag("RustBuffer"),
        FfiType::ForeignBytes => tag("ForeignBytes"),
        FfiType::RustCallStatus => tag("RustCallStatus"),
        FfiType::VoidPointer => tag("VoidPointer"),
        FfiType::Callback(name) => json!({ "tag": "Callback", "name": name }),
        FfiType::Struct(name) => json!({ "tag": "Struct", "name": name }),
        FfiType::Reference(inner) => json!({ "tag": "Reference", "inner": type_desc(inner) }),
        FfiType::MutReference(inner) => json!({ "tag": "MutReference", "inner": type_desc(inner) }),
    }
}

