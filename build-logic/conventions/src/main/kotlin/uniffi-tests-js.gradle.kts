// Runs a fixture's tests in headless Chrome too, through the wasm player. Apply it after
// the fixture's other conventions: the uniffi plugin has to be configured before the js target is
// added.
plugins {
    kotlin("multiplatform")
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
    }
}
