/** Starts the library's worker, and adds in Rust. */
suspend fun addInRust(a: UInt, b: UInt): UInt {
    async_delivery.startWasmWorker()
    return async_delivery.add(a, b)
}
