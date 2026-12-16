import org.jetbrains.kotlin.gradle.ExperimentalJsTestDsl

plugins {
    id("syzygy")
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.metro)
}

kotlin {
    iosArm64()
    iosSimulatorArm64()
    wasmJs {
        browser {
            @OptIn(ExperimentalJsTestDsl::class)
            test { chromium() }
        }
        binaries.executable()
    }

    sourceSets {
        commonMain.dependencies { implementation(project(":feature")) }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.appstate.transform)
            implementation(libs.appstate.transform.testing)
        }
    }
}

check(configurations["commonMainImplementation"].dependencies.count { it.name == "syzygy-projection" } == 1)
