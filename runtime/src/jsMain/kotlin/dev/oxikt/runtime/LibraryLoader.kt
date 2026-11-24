package dev.oxikt.runtime

import kotlinx.coroutines.await

// Instantiating a `.wasm` is asynchronous, but the generated bindings load their library lazily
// and synchronously, as they do with JNA and cinterop. So a library is opened once, up front, with
// `uniffiOpenWasm`, and the bindings of each namespace in it register their signature table when
// they are first used.

private val openedModules = HashMap<String, UniffiNativeModule>()

/**
 * Instantiates the `.wasm` of [cdylibName], which the bindings generated from it then use.
 *
 * [source] is the `.wasm`'s URL, its bytes, or a compiled `WebAssembly.Module`. Opening a library
 * that is already open does nothing.
 */
suspend fun uniffiOpenWasm(cdylibName: String, source: dynamic) {
    if (cdylibName in openedModules) return
    val module = openWasm(source).await()
    // Another caller may have opened it while this one was waiting.
    openedModules.getOrPut(cdylibName) { module }
}

/**
 * Registers a namespace's signature table with the opened `.wasm` of [cdylibName], and returns
 * the C ABI as functions keyed by symbol name.
 *
 * [definitionsJson] is the table as JSON. Throws if the library hasn't been opened.
 */
fun uniffiRegisterWasm(componentName: String, cdylibName: String, definitionsJson: String): dynamic {
    val module = openedModules[cdylibName] ?: throw InternalException(
        "The wasm library '$cdylibName' for '$componentName' isn't open. " +
            "Open it with `uniffiOpenWasm` before using the bindings."
    )
    return module.registerSync(JSON.parse(definitionsJson))
}
