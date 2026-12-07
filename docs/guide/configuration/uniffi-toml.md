# uniffi.toml

Settings that change the generated Kotlin go into a `uniffi.toml` next to the crate's
`Cargo.toml`. Every crate has its own file, so in a [multi-module project](../features/multi-module.md)
each module is configured separately.

```toml
package_name = "com.example.mylib"
generate_immutable_records = true
omit_checksums = true

[custom_types.Url]
type_name = "io.ktor.http.Url"
imports = ["io.ktor.http.Url"]
lift = "Url({})"
lower = "{}.toString()"
```

Unlike other UniFFI generators, the settings are at the top level of the file, not under
`[bindings.kotlin]`.

## Reference

| Key | Default | Description |
| --- | --- | --- |
| `package_name` | `dev.oxikt.<namespace>` | Kotlin package of the generated code. `packageName` in the [Gradle DSL](gradle-dsl.md) takes precedence. |
| `cdylib_name` | the crate's library name | Name of the dynamic library JNA loads on JVM and Android. You only need it if you rename the library. |
| `generate_immutable_records` | `false` | Generate record fields as `val` instead of `var`. See [Records](../features/records-and-enums.md#immutable-records). |
| `mutable_records` | `[]` | Records that keep `var` fields when `generate_immutable_records` is on. |
| `generate_serializable_records` | `false` | Annotate records and enums with `@Serializable`. See [Serialization](../features/serialization.md). |
| `skip_serializer_for` | `[]` | Records and enums that are not annotated. |
| `custom_types.<Name>` | — | Kotlin type for a custom type. See [Custom types](../features/custom-types.md). |
| `external_packages` | inferred | Crate name → Kotlin package for types from other crates. See [External types](../features/external-types.md#package-names-of-external-crates). |
| `omit_checksums` | `false` | Skip the API checksum check at load time. See below. |
| `kotlin_target_version` | — | If `1.9.0` or newer, enums use `entries` instead of `values()`. |
| `async_delivery` | `false` | Every call into Rust suspends, on every target. See below. |

## API checksums

On JVM and Android, the Rust library is loaded at runtime, so the bindings can be paired with the
wrong version of it. To catch that, every exported function has a checksum computed from its
signature. The bindings contain the checksums they were generated from, and compare them with the
ones the loaded library reports when it is first used. On a mismatch they throw
`UniFFI API checksum mismatch` instead of calling a function with the wrong arguments.

The check costs one FFI call per exported function at startup. The Gradle plugin always builds the
library and the bindings from the same sources, so you can skip it:

```toml
omit_checksums = true
```

The separate check of the UniFFI *contract version*, which catches a library built with a
different UniFFI version, always runs. Kotlin/Native links the library statically at build time,
so neither check exists there.

## Async delivery

On Kotlin/JS, the wasm player can run in a web worker, so that Rust doesn't block the page. The
bindings then reach Rust over a message port, and a call can only return once the reply arrives.
So with

```toml
async_delivery = true
```

every function, method and constructor suspends, even those that are synchronous in Rust. The
generated API is shared by all targets, so this changes it on JVM, Android and Kotlin/Native too,
where the calls still run synchronously.

Kotlin can't make every declaration suspend:

- The primary constructor becomes `invoke` on the companion object, so `Counter(5u)` still works
  inside a coroutine.
- The uniffi trait methods become `asyncToString()`, `asyncEquals(other)`, `asyncHashCode()` and
  `asyncCompareTo(other)`. `toString`, `equals` and `hashCode` keep Kotlin's defaults, and the type
  isn't `Comparable`.

Rust can't wait for a Kotlin reply either, so every method of a callback interface or a trait
implemented in Kotlin has to be `async` in Rust. And a worker doesn't share memory with the page,
so functions can't borrow bytes (`&[u8]` in Rust, `[ByRef] bytes` in UDL). Generating the bindings
fails otherwise.

Bindings generated this way call a `.wasm` that runs in a worker. The Gradle plugin writes a worker
script, `<cdylib>-worker.mjs`, and the bindings get a function that starts it. Call it before the
bindings are first used:

```kotlin
my_crate.startWasmWorker()
```

It compiles the `.wasm`, hands it to the worker with one end of a `MessageChannel`, waits until the
worker answers, and connects the bindings to the other end. Concurrent calls share one start, and a
worker that fails to start is terminated.

The `.wasm` and the worker are looked up next to the compiled bindings, by URLs relative to their
module. A bundler such as webpack resolves those URLs as it bundles, and emits the worker as a
chunk and the `.wasm` as an asset. So the files have to be next to every Kotlin/JS output that
contains the bindings: the test bundle's input, an executable, a library's npm package. The plugin
copies them there, for the project with the Rust crate and for every project that applies the
plugin and depends on it, directly or not. A project without Rust of its own, such as an app that
uses the library, applies only the consumer part of the plugin:

```kotlin
plugins {
    kotlin("multiplatform")
    id("dev.oxikt.wasm-consumer")
}
```

It takes the files of a library in the same build from the project that builds it, and those of
a published library from the `wasm` zip published next to its klib.

To run the library in a worker of your own, do what `<cdylib>-worker.mjs` does. Open the `.wasm`
there with `openWasm` from `@ubjs/wasm`, and if the crate uses wasm-bindgen, pass a
`resolveModule` that returns the glue, `<cdylib>_bg.js`, for imports from it. Answer the calls
arriving on one end of a `MessageChannel` with `createReceiver(PLAYER_DEFINITIONS, wasm.registerSync(PLAYER_DEFINITIONS), port)`
from `@ubjs/worker`, with `PLAYER_DEFINITIONS` from `<cdylib>-player-definitions.mjs`. Pass the
other end to `uniffiConnectWasm(cdylibName, port)`. Every namespace in the library shares that
channel.

Browser tests start the generated worker the same way, before the first test.
