package dev.oxikt.runtime

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import kotlin.js.Promise

/**
 * Calls an async Rust function through the player's entry for it.
 *
 * The player runs UniFFI's poll loop: [startEntry] starts the future, and the promise it returns
 * resolves once the future is complete, with the completed value and the outcome in the call
 * status. So a call is one round trip to the player, however many polls the future needs.
 * Cancelling the coroutine aborts the signal, which cancels the future, and the player frees it.
 */
suspend fun <T, F, E : Exception> uniffiRustCallAsyncEntry(
    startEntry: suspend (UniffiRustCallStatus, dynamic) -> Promise<F>,
    liftFunc: (F) -> T,
    errorHandler: UniffiRustCallStatusErrorHandler<E>,
): T {
    val status = UniffiRustCallStatus()
    val abortController: dynamic = js("new AbortController()")
    val call = startEntry(status, abortController.signal)
    val value = try {
        call.await()
    } catch (e: CancellationException) {
        abortController.abort()
        throw e
    }
    uniffiCheckCallStatus(errorHandler, status)
    return liftFunc(value)
}

val UniffiForeignFutureDroppedCallbackImpl: UniffiForeignFutureDroppedCallback = { handle ->
    val job = uniffiForeignFutureHandleMap.remove(handle.uniffiToLong())
    if (!job.isCompleted) {
        job.cancel()
    }
}

inline fun<T> uniffiTraitInterfaceCallAsync(
    crossinline makeCall: suspend () -> T,
    crossinline handleSuccess: (T) -> Unit,
    crossinline handleError: (UniffiRustCallStatusByValue) -> Unit,
): UniffiForeignFutureDroppedCallbackStructUniffiByValue {
    // Using `GlobalScope` is labeled as a "delicate API" and generally discouraged in Kotlin programs, since it breaks structured concurrency.
    // However, our parent task is a Rust future, so we're going to need to break structure concurrency in any case.
    //
    // Uniffi does its best to support structured concurrency across the FFI.
    // If the Rust future is dropped, `UniffiForeignFutureDroppedCallbackImpl` is called, which will cancel the Kotlin coroutine if it's still running.
    @OptIn(DelicateCoroutinesApi::class)
    val job = GlobalScope.launch {
        try {
            handleSuccess(makeCall())
        } catch(e: Exception) {
            val status = UniffiRustCallStatusByValue(
                UNIFFI_CALL_UNEXPECTED_ERROR,
                FfiConverterString.lower(e.toString()),
            )
            handleError(status)
        }
    }
    val handle = uniffiForeignFutureHandleMap.insert(job)
    return UniffiForeignFutureDroppedCallbackStructUniffiByValue(handle, UniffiForeignFutureDroppedCallbackImpl)
}

inline fun<T, reified E: Throwable> uniffiTraitInterfaceCallAsyncWithError(
    crossinline makeCall: suspend () -> T,
    crossinline handleSuccess: (T) -> Unit,
    crossinline handleError: (UniffiRustCallStatusByValue) -> Unit,
    crossinline lowerError: (E) -> RustBufferByValue,
): UniffiForeignFutureDroppedCallbackStructUniffiByValue {
    // See uniffiTraitInterfaceCallAsync for details on `DelicateCoroutinesApi`
    @OptIn(DelicateCoroutinesApi::class)
    val job = GlobalScope.launch {
        try {
            handleSuccess(makeCall())
        } catch(e: Exception) {
            if (e is E) {
                val status = UniffiRustCallStatusByValue(
                    UNIFFI_CALL_ERROR,
                    lowerError(e),
                )
                handleError(status)
            } else {
                val status = UniffiRustCallStatusByValue(
                    UNIFFI_CALL_UNEXPECTED_ERROR,
                    FfiConverterString.lower(e.toString()),
                )
                handleError(status)
            }
        }
    }
    val handle = uniffiForeignFutureHandleMap.insert(job)
    return UniffiForeignFutureDroppedCallbackStructUniffiByValue(handle, UniffiForeignFutureDroppedCallbackImpl)
}

val uniffiForeignFutureHandleMap = UniffiHandleMap<Job>()
