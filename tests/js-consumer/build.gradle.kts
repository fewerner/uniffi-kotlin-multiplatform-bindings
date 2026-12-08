// A Kotlin/JS library without Rust of its own that uses one with Rust bindings, the way an app
// would. Its tests check that the library's `.wasm` and worker reach this project's JS.
plugins {
    kotlin("multiplatform")
    id("dev.oxikt.wasm-consumer")
}

kotlin {
    js {
        // The wasm player is published as ES modules.
        useEsModules()
        browser {
            testTask {
                useKarma {
                    useChromeHeadless()
                }
            }
        }
        binaries.library()
    }

    sourceSets {
        jsMain.dependencies {
            implementation(project(":tests:uniffi:async-delivery"))
        }
        jsTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
