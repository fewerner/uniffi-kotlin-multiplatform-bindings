package dev.oxikt.runtime

import kotlin.js.JsBigInt
import org.khronos.webgl.Uint8Array

// Lifting the values the player returns, for the generated bindings.
//
// When a call fails, the player returns `undefined` and reports the error in the call status,
// which the bindings check right after. So `undefined` becomes a default value here, and the
// status check throws the actual error.

private fun isUndefined(value: dynamic): Boolean = js("value === undefined").unsafeCast<Boolean>()

fun uniffiJsToByte(value: dynamic): Byte = if (isUndefined(value)) 0 else value.unsafeCast<Int>().toByte()

fun uniffiJsToShort(value: dynamic): Short = if (isUndefined(value)) 0 else value.unsafeCast<Int>().toShort()

fun uniffiJsToInt(value: dynamic): Int = if (isUndefined(value)) 0 else value.unsafeCast<Int>()

fun uniffiJsToLong(value: dynamic): Long = if (isUndefined(value)) 0L else value.unsafeCast<JsBigInt>().uniffiToLong()

fun uniffiJsToFloat(value: dynamic): Float = if (isUndefined(value)) 0.0f else value.unsafeCast<Number>().toFloat()

fun uniffiJsToDouble(value: dynamic): Double = if (isUndefined(value)) 0.0 else value.unsafeCast<Number>().toDouble()

fun uniffiJsToRustBuffer(value: dynamic): RustBuffer =
    if (isUndefined(value)) RustBuffer.EMPTY else value.unsafeCast<Uint8Array>().uniffiToRustBuffer()

/**
 * A buffer a synchronous call returned, copied out of the wasm memory it lives in, which [module]
 * then frees.
 *
 * The player hands it out as a view of wasm memory, which only stays valid until the next call.
 */
fun uniffiTakeRustBuffer(module: dynamic, value: dynamic): RustBuffer {
    if (isUndefined(value)) return RustBuffer.EMPTY
    val copy: Uint8Array = value.slice()
    module.rustbuffer_free(value)
    return copy.uniffiToRustBuffer()
}

fun uniffiJsToPointer(value: dynamic): Pointer = Pointer(uniffiJsToInt(value).toLong())
