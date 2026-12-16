plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.metro)
    id("syzygy")
}

kotlin { jvm() }

check(configurations["commonMainImplementation"].dependencies.count { it.name == "syzygy-projection" } == 1)
check(configurations["jvmMainImplementation"].dependencies.none { it.name == "syzygy-projection" })
