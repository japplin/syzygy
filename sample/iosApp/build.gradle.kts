plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "SyzygySample"
            isStatic = true
            binaryOption("bundleId", "io.github.japplin.syzygy.shared")
        }
    }

    // Keep the shared app and its generated Metro types out of the Swift header.
    sourceSets.commonMain.dependencies {
        implementation(project(":sample:shared"))
    }
}
