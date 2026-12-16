plugins {
    id("syzygy")
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.metro)
}

dependencies {
    implementation(project(":feature"))
    testImplementation(libs.junit)
}

check(configurations["implementation"].dependencies.count { it.name == "syzygy-projection" } == 1)
