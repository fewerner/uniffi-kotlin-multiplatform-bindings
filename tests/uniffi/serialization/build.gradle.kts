plugins {
    id("uniffi-tests-from-library")
    id("uniffi-tests-js")
    alias(libs.plugins.kotlinx.serialization)
}

uniffi.formatCode = true

kotlin {
    sourceSets.commonTest.dependencies {
        implementation(libs.kotlinx.serialization.json)
    }
}