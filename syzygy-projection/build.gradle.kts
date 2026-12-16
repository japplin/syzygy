import org.jetbrains.kotlin.gradle.ExperimentalJsTestDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp)
    alias(libs.plugins.metro)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

group = "syzygy"
version = libs.versions.syzygy.get()

kotlin {
    @OptIn(ExperimentalAbiValidation::class)
    abiValidation()

    iosArm64()
    iosSimulatorArm64()
    wasmJs {
        browser {
            @OptIn(ExperimentalJsTestDsl::class)
            test { chromium() }
        }
        // Compose bundles the Skiko runtime for browser tests only on executable targets.
        binaries.executable()
    }

    jvm {
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
    }

    android {
        namespace = "syzygy.projection"
        compileSdk {
            version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = 1 }
        }
        minSdk = libs.versions.minSdk.get().toInt()
        withHostTest { isReturnDefaultValues = true }
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":syzygy"))
            api(libs.compose.animation)
            api(libs.compose.multiplatform.ui)
            implementation(libs.compose.runtime.retain)
            implementation(libs.kotlinx.coroutines.core)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.appstate.transform.testing)
        }
    }
}
