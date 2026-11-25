/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

//! A crate that calls into JavaScript through wasm-bindgen on wasm, and computes the same results
//! natively elsewhere.

// Links the helper crate, whose allocator the wasm player calls, though nothing here uses it.
#[cfg(target_arch = "wasm32")]
extern crate uniffi_runtime_wasm as _;

/// The absolute value of `x`, from JavaScript's `Math.abs` on wasm.
#[uniffi::export]
fn absolute(x: f64) -> f64 {
    #[cfg(target_arch = "wasm32")]
    return js_sys::Math::abs(x);
    #[cfg(not(target_arch = "wasm32"))]
    return x.abs();
}

/// `text` as a JSON string, from JavaScript's `JSON.stringify` on wasm. Natively, only for text
/// that needs no escaping.
#[uniffi::export]
fn json_string(text: String) -> String {
    #[cfg(target_arch = "wasm32")]
    return js_sys::JSON::stringify(&wasm_bindgen::JsValue::from_str(&text))
        .expect("a string always stringifies")
        .into();
    #[cfg(not(target_arch = "wasm32"))]
    return format!("\"{text}\"");
}

uniffi::setup_scaffolding!("wasm_bindgen");
