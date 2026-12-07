package dev.oxikt.runtime

import kotlinx.coroutines.await
import kotlin.js.Promise

// Instantiating a `.wasm` is asynchronous, but the generated bindings load their library lazily
// and synchronously, as they do with JNA and cinterop. So a library is opened once, up front, with
// `uniffiOpenWasm`, and the bindings of each namespace in it register their signature table when
// they are first used.

private val openedModules = HashMap<String, UniffiNativeModule>()

// Libraries another thread opened, by the port to it.
private val connectedPorts = HashMap<String, dynamic>()

// The C ABI of each connected library, once a namespace registered the library's table, for every
// namespace in it to share.
private val libraries = HashMap<String, dynamic>()

/**
 * Instantiates the `.wasm` of [cdylibName], which the bindings generated from it then use.
 *
 * [source] is the `.wasm`'s URL, its bytes, or a compiled `WebAssembly.Module`. Opening a library
 * that is already open does nothing.
 *
 * A crate using wasm-bindgen imports from the JS glue staged next to its `.wasm` as
 * `<name>_bg.js`. Pass that module as [wasmBindgenGlue], imported as a namespace.
 */
suspend fun uniffiOpenWasm(cdylibName: String, source: dynamic, wasmBindgenGlue: dynamic = null) {
    if (cdylibName in openedModules || cdylibName in connectedPorts) return
    val options: dynamic = js("({})")
    if (wasmBindgenGlue != null) {
        // The rewritten `.wasm` imports the glue by its file name.
        val resolveModule: (String) -> Promise<Any?> = { name ->
            Promise.resolve<Any?>(if (name.endsWith("_bg.js")) wasmBindgenGlue else null)
        }
        options.resolveModule = resolveModule
    }
    val module = openWasm(source, options).await()
    // Another caller may have opened it while this one was waiting.
    openedModules.getOrPut(cdylibName) { module }
}

/**
 * Has the bindings generated from [cdylibName] call its `.wasm` through [port], which leads to a
 * worker that opened it.
 *
 * At the other end of [port], `createReceiver` from `@ubjs/worker` answers the calls, built from
 * the library's signature table: `PLAYER_DEFINITIONS`, in the `<cdylibName>-player-definitions.mjs`
 * the bindgen writes. Messages wait in the port until the receiver starts.
 *
 * Bindings generated with `async_delivery` call a library only this way, and other bindings
 * can't, since every call returns a promise. Connect before the bindings are first used.
 * Connecting a library that is open or connected already does nothing.
 */
fun uniffiConnectWasm(cdylibName: String, port: dynamic) {
    if (cdylibName in openedModules || cdylibName in connectedPorts) return
    connectedPorts[cdylibName] = port
}

/**
 * Registers a namespace's signature table with the opened `.wasm` of [cdylibName], and returns
 * the C ABI as functions keyed by symbol name.
 *
 * [definitionsJson] is the table as JSON, the library's with [asyncDelivery]. Throws if the
 * library isn't connected for bindings generated with [asyncDelivery], or open for others.
 */
fun uniffiRegisterWasm(
    componentName: String,
    cdylibName: String,
    definitionsJson: String,
    asyncDelivery: Boolean = false,
): dynamic {
    val port = connectedPorts[cdylibName]
    if (port != null) {
        if (!asyncDelivery) {
            throw InternalException(
                "The wasm library '$cdylibName' is connected through a port, but the bindings for " +
                    "'$componentName' call it synchronously. Generate them with `async_delivery`."
            )
        }
        // One sender for the whole library, see `uniffiConnectWasm`.
        return libraries.getOrPut(cdylibName) { createSender(JSON.parse(definitionsJson), port) }
    }
    if (asyncDelivery) {
        throw InternalException(
            "The bindings for '$componentName' call the wasm library '$cdylibName' in a worker, " +
                "but it isn't connected. Connect it with `uniffiConnectWasm` before using the bindings."
        )
    }
    val module = openedModules[cdylibName] ?: throw InternalException(
        "The wasm library '$cdylibName' for '$componentName' isn't open. " +
            "Open it with `uniffiOpenWasm` before using the bindings."
    )
    return module.registerSync(JSON.parse(definitionsJson))
}
