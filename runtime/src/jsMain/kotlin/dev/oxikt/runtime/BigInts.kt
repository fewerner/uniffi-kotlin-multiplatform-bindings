package dev.oxikt.runtime

import kotlin.js.JsBigInt

// The player passes 64-bit integers and handles as native `BigInt`s. Kotlin's own `toJsBigInt()`
// is only a cast when the final program is compiled with `-Xes-long-as-bigint`, which the
// consuming app decides, not us. These conversions go through two 32-bit halves instead, so they
// are correct in both modes.

private val bigIntFromHalves: (Int, Int) -> JsBigInt =
    js("(function (high, low) { return BigInt.asIntN(64, (BigInt(high) << BigInt(32)) | BigInt(low >>> 0)); })")
private val highHalf: (JsBigInt) -> Int = js("(function (b) { return Number(BigInt.asIntN(32, b >> BigInt(32))); })")
private val lowHalf: (JsBigInt) -> Int = js("(function (b) { return Number(BigInt.asIntN(32, b)); })")

/** This value as a signed 64-bit `BigInt`, for 64-bit integer and handle arguments. */
fun Long.uniffiToBigInt(): JsBigInt = bigIntFromHalves((this ushr 32).toInt(), toInt())

/** This value as a `Long`; `BigInt`s outside the signed 64-bit range wrap around. */
fun JsBigInt.uniffiToLong(): Long =
    (highHalf(this).toLong() shl 32) or (lowHalf(this).toLong() and 0xffffffffL)
