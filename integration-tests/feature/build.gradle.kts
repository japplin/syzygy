plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.metro)
    id("syzygy")
}

kotlin {
    jvm()
    iosArm64()
    iosSimulatorArm64()
    wasmJs { browser() }
}

check(configurations["commonMainImplementation"].dependencies.count { it.name == "syzygy-projection" } == 1)
check(configurations["jvmMainImplementation"].dependencies.none { it.name == "syzygy-projection" })
check(configurations["wasmJsMainImplementation"].dependencies.none { it.name == "syzygy-projection" })
