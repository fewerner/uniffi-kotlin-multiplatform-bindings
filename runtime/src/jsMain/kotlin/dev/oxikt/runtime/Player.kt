@file:JsModule("@ubjs/wasm")

package dev.oxikt.runtime

import kotlin.js.Promise

// The wasm player from uniffi-bindgen-react-native. It instantiates a crate's `.wasm` and builds
// callables for its C ABI from a signature table, so these bindings only need the table and never
// touch wasm memory themselves.

/**
 * Instantiates a crate's `.wasm`.
 *
 * A string is a URL to fetch. Raw bytes and an already compiled `WebAssembly.Module` work too.
 */
external fun openWasm(source: dynamic, options: dynamic = definedExternally): Promise<UniffiNativeModule>

/** A `.wasm` the player has instantiated. */
external class UniffiNativeModule {
    /** Registers a signature table and returns the crate's C ABI as functions keyed by symbol name. */
    fun registerSync(definitions: dynamic): dynamic
}
