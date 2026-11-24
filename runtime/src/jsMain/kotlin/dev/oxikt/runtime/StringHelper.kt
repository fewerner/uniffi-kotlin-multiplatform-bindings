package dev.oxikt.runtime

object FfiConverterString: FfiConverter<String, RustBufferByValue> {
    // Note: we don't inherit from FfiConverterRustBuffer, because we use a
    // special encoding when lowering/lifting.  We can use `RustBuffer.len` to
    // store our length and avoid writing it out to the buffer.
    override fun lift(value: RustBufferByValue): String {
        require(value.len <= Int.MAX_VALUE) {
            "cannot handle RustBuffer longer than Int.MAX_VALUE bytes: length is ${value.len}"
        }
        val byteArr = value.asByteBuffer()?.get(value.len.toInt()) ?: return ""
        return byteArr.decodeToString()
    }

    override fun read(buf: ByteBuffer): String {
        val len = buf.getInt()
        val byteArr = buf.get(len)
        return byteArr.decodeToString()
    }

    // The encoded bytes are the buffer: the player copies them into wasm memory for the call.
    override fun lower(value: String): RustBufferByValue {
        val bytes = value.encodeToByteArray()
        return RustBuffer(bytes, bytes.size.toLong())
    }

    // We aren't sure exactly how many bytes our string will be once it's UTF-8
    // encoded.  Allocate 3 bytes per UTF-16 code unit which will always be
    // enough.
    override fun allocationSize(value: String): ULong {
        val sizeForLength = 4UL
        val sizeForString = value.length.toULong() * 3UL
        return sizeForLength + sizeForString
    }

    override fun write(value: String, buf: ByteBuffer) {
        val bytes = value.encodeToByteArray()
        buf.putInt(bytes.size)
        buf.put(bytes)
    }
}
