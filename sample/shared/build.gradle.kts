import org.jetbrains.kotlin.gradle.ExperimentalJsTestDsl
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.metro)
    id("syzygy")
}

kotlin {
    android {
        namespace = "syzygy.sample.shared"
        compileSdk {
            version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = 1 }
        }
        minSdk = libs.versions.minSdk.get().toInt()
        withHostTest { isReturnDefaultValues = true }
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
    }
    jvm("desktop") {
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
    }
    iosArm64()
    iosSimulatorArm64()
    wasmJs {
        browser {
            commonWebpackConfig { outputFileName = "syzygy.js" }
            @OptIn(ExperimentalJsTestDsl::class)
            test { chromium() }
        }
        binaries.executable()
    }

    // Android renders in the activity tests. The other platforms share Compose UI tests.
    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("skiko") {
                withJvm()
                withIos()
                withWasmJs()
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.multiplatform.foundation)
            implementation(libs.compose.multiplatform.material3)
            implementation(libs.androidx.navigationevent.compose)
            implementation(libs.appstate.transform)
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.appstate.transform.testing)
        }
        getByName("skikoTest").dependencies {
            implementation(libs.compose.multiplatform.test)
            implementation(libs.kotlinx.coroutines.test)
        }
        getByName("desktopMain").dependencies {
            implementation(libs.kotlinx.coroutines.swing)
        }
    }
}

tasks.named<ProcessResources>("wasmJsProcessResources") {
    from(rootProject.file("docs/assets/mark.svg"))
}

// Kotlin stages both Wasm variants in the same npm directory. Finish bundling
// production before replacing its inputs when both variants are requested.
tasks.named("wasmJsDevelopmentExecutableCompileSync") {
    mustRunAfter("wasmJsBrowserProductionWebpack")
}

compose.desktop {
    application {
        mainClass = "syzygy.sample.MainKt"
    }
}
