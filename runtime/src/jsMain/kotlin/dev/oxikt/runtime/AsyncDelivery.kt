package dev.oxikt.runtime

import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.await
import kotlinx.coroutines.withContext
import kotlin.js.Promise

// With `async_delivery`, the bindings call a `.wasm` running in a worker, where every call returns
// a promise of its result.

/**
 * Calls a synchronous Rust function and waits for its result.
 *
 * The call runs to completion once it has started, so waiting for it can't be cancelled either:
 * dropping its result could leak a handle it returned.
 */
suspend fun <T, E : Exception> uniffiRustCallAwait(
    errorHandler: UniffiRustCallStatusErrorHandler<E>,
    call: suspend (UniffiRustCallStatus) -> Promise<T>,
): T {
    val status = UniffiRustCallStatus()
    val result = call(status)
    val value = withContext(NonCancellable) { result.await() }
    uniffiCheckCallStatus(errorHandler, status)
    return value
}

/** A promise of [result] lifted with [lift]. */
fun <T> uniffiLiftLater(result: dynamic, lift: (dynamic) -> T): Promise<T> =
    result.unsafeCast<Promise<Any?>>().then { lift(it) }

/**
 * The result of a call that the bindings can't wait for, such as cloning or freeing a handle.
 *
 * The worker replies later, so [unanswered] stands in for the reply, and a failure is only logged.
 * Messages to the worker arrive in order, so the call still runs before any call made after it.
 */
fun uniffiResultNow(result: dynamic, unanswered: dynamic): dynamic {
    result.unsafeCast<Promise<Any?>>().catch { error -> console.error("A call into Rust failed:", error) }
    return unanswered
}

/**
 * Runs [block] when it's first awaited, and gives every later await the same result.
 *
 * Awaits that overlap share one run. If [block] fails, they all get the failure, but it isn't
 * kept: the next await runs [block] again. A call made before the library is opened or
 * connected fails, and calls after that must still work.
 */
class UniffiOnce<T>(private val block: suspend () -> T) {
    private var run: Deferred<T>? = null

    @OptIn(DelicateCoroutinesApi::class)
    suspend fun await(): T {
        val current = run ?: GlobalScope.async { block() }.also { run = it }
        try {
            return current.await()
        } catch (e: Throwable) {
            // A failed run is cancelled. If only this caller was cancelled, the run goes on for
            // the others.
            if (current.isCancelled && run === current) run = null
            throw e
        }
    }
}
