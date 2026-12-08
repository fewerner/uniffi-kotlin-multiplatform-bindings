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
    Ok(serde_json::to_string(&player_table(ci))?)
}

/// The signature table of every namespace in a library, as JSON.
///
/// With `async_delivery`, the bindings can call a library that another thread opened, through
/// one channel for the whole library: messages on two channels aren't ordered, so a call through
/// one namespace's channel could overtake a handle clone sent through another's. Both ends of
/// that channel are built from this table.
pub fn library_player_definitions<'a>(
    cis: impl IntoIterator<Item = &'a ComponentInterface>,
) -> Result<String> {
    let mut library = Map::new();
    for ci in cis {
        let Value::Object(table) = player_table(ci) else {
            unreachable!("a signature table is an object")
        };
        for (key, value) in table {
            match (library.get_mut(&key), value) {
                // Every crate in a library exports the same `rustbuffer_*` functions under its
                // own name, so any crate's will do.
                (Some(_), _) if key == "symbols" => {}
                (Some(Value::Object(entries)), Value::Object(more)) => entries.extend(more),
                (_, value) => {
                    library.insert(key, value);
                }
            }
        }
    }
    Ok(serde_json::to_string(&library)?)
}

fn player_table(ci: &ComponentInterface) -> Value {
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
    table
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

#[cfg(test)]
mod test {
    use super::*;

    fn table(udl: &str) -> Value {
        let mut ci = ComponentInterface::from_webidl(udl, "probe").unwrap();
        ci.derive_ffi_funcs().unwrap();
        serde_json::from_str(&player_definitions(&ci).unwrap()).unwrap()
    }

    fn interface(udl: &str, crate_name: &str) -> ComponentInterface {
        let mut ci = ComponentInterface::from_webidl(udl, crate_name).unwrap();
        ci.derive_ffi_funcs().unwrap();
        ci
    }

    /// One sender and receiver serve every namespace in a library, so its table has every
    /// namespace's functions, and the `rustbuffer_*` symbols of one of them.
    #[test]
    fn a_library_table_has_every_namespaces_functions() {
        let first = interface("namespace first { u8 one(); };", "first");
        let second = interface("namespace second { u8 two(); };", "second");
        let table: Value =
            serde_json::from_str(&library_player_definitions([&first, &second]).unwrap()).unwrap();

        let functions = table["functions"].as_object().unwrap();
        for function in [
            first.get_function_definition("one"),
            second.get_function_definition("two"),
        ] {
            let name = function.unwrap().ffi_func().name().to_owned();
            assert!(
                functions.contains_key(&name),
                "{name} missing from {:?}",
                functions.keys()
            );
        }
        assert_eq!(
            table["symbols"]["rustbuffer_alloc"],
            "ffi_first_rustbuffer_alloc"
        );
    }

    #[test]
    fn rust_buffer_exports_are_symbols_not_functions() {
        let table = table("namespace probe {};");
        assert_eq!(
            table["symbols"],
            json!({
                "rustbuffer_alloc": "ffi_probe_rustbuffer_alloc",
                "rustbuffer_free": "ffi_probe_rustbuffer_free",
                "rustbuffer_from_bytes": "ffi_probe_rustbuffer_from_bytes",
            })
        );
        let functions = table["functions"].as_object().unwrap();
        assert!(
            functions.keys().all(|name| !name.contains("rustbuffer")),
            "{:?}",
            functions.keys()
        );
    }

    /// UniFFI defines the `rust_future_*` exports for every crate, so only their continuation is
    /// reachable without callback interfaces.
    #[test]
    fn unused_builtins_are_left_out() {
        let table = table(
            r#"
            namespace probe {
                i16 get();
            };
        "#,
        );
        let callbacks: Vec<&String> = table["callbacks"].as_object().unwrap().keys().collect();
        assert_eq!(callbacks, ["RustFutureContinuationCallback"]);
        assert_eq!(table["structs"], json!({}));
    }

    #[test]
    fn functions_list_their_ffi_signature() {
        let table = table(
            r#"
            namespace probe {
                i64 count(string text, u8 limit);
            };
        "#,
        );
        assert_eq!(
            table["functions"]["uniffi_probe_fn_func_count"],
            json!({
                "args": [{ "tag": "RustBuffer" }, { "tag": "UInt8" }],
                "ret": { "tag": "Int64" },
                "hasRustCallStatus": true,
            })
        );
        assert_eq!(
            table["functions"]["ffi_probe_uniffi_contract_version"],
            json!({ "args": [], "ret": { "tag": "UInt32" }, "hasRustCallStatus": false })
        );
    }

    /// The player runs the poll loop, so a call is one round trip to the player.
    #[test]
    fn async_functions_name_the_exports_the_player_polls_their_futures_with() {
        let table = table(
            r#"
            namespace probe {
                [Async]
                u32 later();
            };
        "#,
        );
        assert_eq!(
            table["functions"]["uniffi_probe_fn_func_later"],
            json!({
                "args": [],
                "ret": { "tag": "Handle" },
                "hasRustCallStatus": false,
                "async": {
                    "poll": "ffi_probe_rust_future_poll_u32",
                    "cancel": "ffi_probe_rust_future_cancel_u32",
                    "complete": "ffi_probe_rust_future_complete_u32",
                    "free": "ffi_probe_rust_future_free_u32",
                    "ret": { "tag": "UInt32" },
                },
            })
        );
    }

    #[test]
    fn async_methods_without_a_result_complete_to_void() {
        let table = table(
            r#"
            namespace probe {};
            interface Probe {
                constructor();
                [Async]
                void wait();
            };
        "#,
        );
        assert_eq!(
            table["functions"]["uniffi_probe_fn_method_probe_wait"]["async"],
            json!({
                "poll": "ffi_probe_rust_future_poll_void",
                "cancel": "ffi_probe_rust_future_cancel_void",
                "complete": "ffi_probe_rust_future_complete_void",
                "free": "ffi_probe_rust_future_free_void",
                "ret": { "tag": "Void" },
            })
        );
    }

    #[test]
    fn sync_functions_have_no_async_entry() {
        let table = table(
            r#"
            namespace probe {
                u32 now();
            };
        "#,
        );
        assert!(table["functions"]["uniffi_probe_fn_func_now"].get("async").is_none());
    }

    #[test]
    fn vtable_methods_return_through_out_return() {
        let table = table(
            r#"
            namespace probe {};

            callback interface Logger {
                void log(string message);
                u32 count();
            };
        "#,
        );
        assert_eq!(
            table["callbacks"]["CallbackInterfaceLoggerMethod0"],
            json!({
                "args": [{ "tag": "UInt64" }, { "tag": "RustBuffer" }],
                "ret": { "tag": "Void" },
                "hasRustCallStatus": true,
                "outReturn": true,
            })
        );
        assert_eq!(
            table["callbacks"]["CallbackInterfaceLoggerMethod1"],
            json!({
                "args": [{ "tag": "UInt64" }],
                "ret": { "tag": "UInt32" },
                "hasRustCallStatus": true,
                "outReturn": true,
            })
        );
        assert_eq!(
            table["structs"]["VTableCallbackInterfaceLogger"],
            json!([
                { "name": "uniffi_free", "type": { "tag": "Callback", "name": "CallbackInterfaceFree" } },
                { "name": "uniffi_clone", "type": { "tag": "Callback", "name": "CallbackInterfaceClone" } },
                { "name": "log", "type": { "tag": "Callback", "name": "CallbackInterfaceLoggerMethod0" } },
                { "name": "count", "type": { "tag": "Callback", "name": "CallbackInterfaceLoggerMethod1" } },
            ])
        );
        assert_eq!(
            table["functions"]["uniffi_probe_fn_init_callback_vtable_logger"]["args"],
            json!([{ "tag": "Reference", "inner": { "tag": "Struct", "name": "VTableCallbackInterfaceLogger" } }])
        );
    }

    #[test]
    fn async_vtable_methods_return_their_dropped_callback() {
        let table = table(
            r#"
            namespace probe {};

            [Trait, WithForeign]
            interface Fetcher {
                [Async]
                string fetch(string key);
            };
        "#,
        );
        assert_eq!(
            table["callbacks"]["CallbackInterfaceFetcherMethod0"],
            json!({
                "args": [
                    { "tag": "UInt64" },
                    { "tag": "RustBuffer" },
                    { "tag": "Callback", "name": "ForeignFutureCompleteRustBuffer" },
                    { "tag": "UInt64" },
                ],
                "ret": { "tag": "Struct", "name": "ForeignFutureDroppedCallbackStruct" },
                "hasRustCallStatus": false,
                "outReturn": true,
            })
        );
    }
}
