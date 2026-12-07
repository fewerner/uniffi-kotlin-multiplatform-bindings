@file:JsModule("@ubjs/worker")

package dev.oxikt.runtime

// The message channel from uniffi-bindgen-react-native. A sender in the calling thread forwards
// each call over a `MessagePort` to a receiver in the worker running the `.wasm`, which calls the
// player there and posts the result back.

/**
 * Returns the C ABI described by [definitions] as functions that forward each call over [port]
 * and return a promise of its result.
 */
external fun createSender(definitions: dynamic, port: dynamic): dynamic
