package dev.oxikt.runtime

// Structs cross the player as plain JS objects with UniFFI's field names. These are the ones the
// runtime itself hands to Rust.

/** What a foreign future hands Rust: a handle, and the function Rust calls when it drops it. */
class UniffiForeignFutureDroppedCallbackStruct(
    var handle: Long = 0L,
    var free: UniffiForeignFutureDroppedCallback? = null,
) {
    /** This struct as the JS object the player reads. */
    fun uniffiToJs(): dynamic {
        val obj: dynamic = js("({})")
        obj.handle = handle.uniffiToBigInt()
        obj.free = free
        return obj
    }
}

// The player has no separate by-value form.
typealias UniffiForeignFutureDroppedCallbackStructUniffiByValue = UniffiForeignFutureDroppedCallbackStruct
