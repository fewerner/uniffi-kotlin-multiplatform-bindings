package dev.oxikt.runtime

import kotlin.js.JsBigInt

//////// POINTER ////////
// The player never hands out wasm addresses, so a pointer is only ever an opaque number here.
actual class Pointer actual constructor(val value: Long)
actual val NullPointer: Pointer? = null
actual fun getPointerNativeValue(ptr: Pointer): Long = ptr.value
actual fun Long.toPointer(): Pointer = Pointer(this)

//////// HELPERS ////////
/**
 * A `RustCallStatus`, as the JS object the player reads and writes.
 *
 * The player sets `code` after each call, and on failure `errorBuf`, already copied out of wasm
 * memory into a `Uint8Array`. Callbacks hand Rust their status the same way.
 */
class UniffiRustCallStatus private constructor(val jsObject: dynamic) {
    constructor() : this(js("({ code: 0 })"))

    constructor(code: Byte, errorBuf: RustBufferByValue) : this() {
        this.code = code
        this.errorBuf = errorBuf
    }

    var code: Byte
        get() = (jsObject.code as Int).toByte()
        set(value) {
            jsObject.code = value.toInt()
        }

    var errorBuf: RustBufferByValue
        get() = (jsObject.errorBuf as? org.khronos.webgl.Uint8Array)?.uniffiToRustBuffer() ?: RustBuffer.EMPTY
        set(value) {
            jsObject.errorBuf = value.uniffiToUint8Array()
        }
}

// The player has no separate by-value form: Rust only ever sees the struct it writes itself.
typealias UniffiRustCallStatusByValue = UniffiRustCallStatus

object UniffiRustCallStatusHelper
inline fun <U> UniffiRustCallStatusHelper.withReference(
    block: (UniffiRustCallStatus) -> U
): U = block(UniffiRustCallStatus())

/////// CALLBACKS ////////
// The player turns each distinct JS function into a wasm trampoline once and calls Rust's
// arguments into it, with 64-bit values as `BigInt`s. So callbacks are plain JS functions here,
// and each runtime callback is created once rather than per call.
typealias UniffiRustFutureContinuationCallback = (handle: JsBigInt, pollResult: Int) -> Unit
typealias UniffiForeignFutureDroppedCallback = (handle: JsBigInt) -> Unit
typealias UniffiCallbackInterfaceFree = (handle: JsBigInt) -> Unit
typealias UniffiCallbackInterfaceClone = (handle: JsBigInt) -> JsBigInt
