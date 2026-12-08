@file:OptIn(DelicateCoroutinesApi::class)

package dev.oxikt.runtime

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async
import kotlinx.coroutines.await
import kotlin.js.Promise
import kotlin.js.json

// Instantiating a `.wasm` is asynchronous, but the generated bindings load their library lazily
// and synchronously, as they do with JNA and cinterop. So a library is opened once, up front, with
// `uniffiOpenWasm`, and the bindings of each namespace in it register their signature table when
// they are first used.

private val openedModules = HashMap<String, UniffiNativeModule>()

// Libraries another thread opened, by the port to it.
private val connectedPorts = HashMap<String, dynamic>()

// Workers starting for a library, see `uniffiStartWasmWorker`.
private val startingWorkers = HashMap<String, Deferred<Unit>>()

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
 * Starts a dedicated worker that opens the `.wasm` of [cdylibName], and has the bindings call it
 * there through [uniffiConnectWasm].
 *
 * [createWorker] starts the worker from `<cdylibName>-worker.mjs`, which the Gradle plugin puts
 * next to the `.wasm`. It's the caller's code so that a bundler sees the
 * `new Worker(new URL(..., import.meta.url))` it needs to bundle the script. [source] is the
 * `.wasm`'s URL, which is compiled on this thread so that a relative URL resolves against the
 * page, or its bytes, or a compiled `WebAssembly.Module`.
 *
 * Concurrent calls share one start. If the worker fails to start, it's terminated and the next
 * call tries again. Calling this for a library that is open or connected already does nothing.
 */
suspend fun uniffiStartWasmWorker(cdylibName: String, source: dynamic, createWorker: () -> dynamic) {
    if (cdylibName in openedModules || cdylibName in connectedPorts) return
    val start = startingWorkers.getOrPut(cdylibName) {
        GlobalScope.async(start = CoroutineStart.LAZY) { startWorker(cdylibName, source, createWorker) }
    }
    try {
        start.await()
    } finally {
        // A failed start is forgotten, so that the next call tries again.
        if (start.isCancelled && startingWorkers[cdylibName] === start) {
            startingWorkers.remove(cdylibName)
        }
    }
}

private suspend fun startWorker(cdylibName: String, source: dynamic, createWorker: () -> dynamic) {
    val isUrl: Boolean = js("(value) => typeof value === 'string' || value instanceof URL")(source)
    val module: dynamic = if (isUrl) {
        val fetch: dynamic = js("fetch")
        js("WebAssembly").compileStreaming(fetch(source)).unsafeCast<Promise<dynamic>>().await()
    } else {
        source
    }
    val worker = createWorker()
    val channel: dynamic = js("new MessageChannel()")
    try {
        Promise<Unit> { resolve, reject ->
            worker.onmessage = { event: dynamic ->
                if (event.data.ok == true) {
                    resolve(Unit)
                } else {
                    reject(InternalException("The worker couldn't open '$cdylibName': ${event.data.error}"))
                }
            }
            // Fires if the script fails to load or throws, so that this doesn't wait forever.
            worker.onerror = { event: dynamic ->
                // A module script that fails to load, or whose imports do, fires a plain `Event`
                // without a message.
                val reason = event.message ?: "its script or one of its imports didn't load"
                reject(InternalException("The worker for '$cdylibName' failed: $reason"))
            }
            worker.postMessage(json("source" to module, "port" to channel.port2), arrayOf(channel.port2))
        }.await()
    } catch (e: Throwable) {
        worker.terminate()
        channel.port1.close()
        throw e
    } finally {
        worker.onmessage = null
        worker.onerror = null
    }
    uniffiConnectWasm(cdylibName, channel.port1)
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
                "but it isn't connected. Start its worker with the generated `startWasmWorker()`, or " +
                "connect it with `uniffiConnectWasm`, before using the bindings."
        )
    }
    val module = openedModules[cdylibName] ?: throw InternalException(
        "The wasm library '$cdylibName' for '$componentName' isn't open. " +
            "Open it with `uniffiOpenWasm` before using the bindings."
    )
    return module.registerSync(JSON.parse(definitionsJson))
}
