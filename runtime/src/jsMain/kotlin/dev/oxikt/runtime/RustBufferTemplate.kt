package dev.oxikt.runtime

import org.khronos.webgl.Int8Array
import org.khronos.webgl.Uint8Array

/**
 * The bytes of a `RustBuffer`, held in Kotlin.
 *
 * Unlike on the JVM and native, the bytes never live in Rust's memory here: a `.wasm` has its own
 * linear memory, and the player copies a buffer into it for each call and out of it for each
 * return. So allocating is a Kotlin allocation and freeing is up to the garbage collector.
 */
class RustBuffer(val data: ByteArray?, val len: Long) {
    val capacity: Long get() = data?.size?.toLong() ?: 0L

    companion object {
        val EMPTY = RustBuffer(null, 0L)
    }
}

typealias RustBufferByValue = RustBuffer

fun RustBuffer.asByteBuffer(): ByteBuffer? {
    require(len <= Int.MAX_VALUE) {
        "cannot handle RustBuffer longer than Int.MAX_VALUE bytes: length is $len"
    }
    return ByteBuffer(data ?: return null, len.toInt())
}

/** The buffer's bytes as the `Uint8Array` the player takes, without copying them. */
fun RustBuffer.uniffiToUint8Array(): Uint8Array {
    val bytes = data?.unsafeCast<Int8Array>() ?: return Uint8Array(0)
    return Uint8Array(bytes.buffer, bytes.byteOffset, len.toInt())
}

/** A `Uint8Array` the player returned, as a buffer, without copying it. */
fun Uint8Array.uniffiToRustBuffer(): RustBuffer =
    RustBuffer(Int8Array(buffer, byteOffset, length).unsafeCast<ByteArray>(), length.toLong())

// A borrowed view of foreign-owned bytes: the `ForeignBytes` a `&[u8]` argument
// (`[ByRef] bytes` in UDL) crosses the FFI as. The player copies the bytes into wasm memory for
// the call, so a view of the caller's array is all it needs.
typealias ForeignBytes = Uint8Array

typealias ForeignBytesByValue = Uint8Array

/** Lend [value] to Rust as a `ForeignBytes` for the duration of [block]. */
inline fun <R> withForeignBytes(value: ByteArray, block: (ForeignBytesByValue) -> R): R {
    val bytes = value.unsafeCast<Int8Array>()
    return block(Uint8Array(bytes.buffer, bytes.byteOffset, bytes.length))
}

object RustBufferHelper {
    fun allocValue(size: ULong = 0UL): RustBufferByValue {
        require(size <= Int.MAX_VALUE.toULong()) {
            "cannot allocate a RustBuffer longer than Int.MAX_VALUE bytes: size is $size"
        }
        return RustBuffer(ByteArray(size.toInt()), size.toLong())
    }

    // Nothing to free: the bytes are a Kotlin array.
    @Suppress("UNUSED_PARAMETER")
    fun free(buf: RustBufferByValue) {}
}
