import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp)
    alias(libs.plugins.metro)
    alias(libs.plugins.kotlin.compose)
}

group = "syzygy"
version = libs.versions.syzygy.get()

kotlin {
    jvm {
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
    }

    android {
        namespace = "syzygy.projection"
        compileSdk {
            version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = 1 }
        }
        minSdk = libs.versions.minSdk.get().toInt()
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":syzygy"))
            api(libs.compose.animation)
            api(libs.compose.multiplatform.ui)
            implementation(libs.compose.runtime.retain)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
        }
        jvmTest.dependencies {
            implementation(libs.junit)
            implementation(libs.appstate.transform.testing)
        }
    }
}
