plugins {
    id("uniffi-tests-from-library")
    id("uniffi-tests-js")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                implementation(kotlin("reflect"))
            }
        }
    }
}