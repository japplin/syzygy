import org.jetbrains.kotlin.gradle.ExperimentalJsTestDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp)
    alias(libs.plugins.kotlin.compose)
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
    }

    jvm {
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
    }

    android {
        namespace = "syzygy"
        compileSdk {
            version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = 1 }
        }
        minSdk = libs.versions.minSdk.get().toInt()
        withHostTest { isReturnDefaultValues = true }
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.compose.runtime)
            implementation(libs.compose.runtime.retain)
            implementation(libs.compose.hot.reload.api)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.metro.runtime.coroutines)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.appstate.transform.testing)
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmTest.dependencies {
            implementation(libs.molecule.runtime)
            implementation(libs.turbine)
        }
    }
}
