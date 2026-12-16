import org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenEnvSpec
import org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenPlugin
import org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsEnvSpec
import org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsPlugin
import org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnPlugin
import org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnRootEnvSpec

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.metro) apply false
}

// Resolve tools from the restricted repositories in settings.gradle.kts.
plugins.withType<WasmNodeJsPlugin> {
    extensions.getByType<WasmNodeJsEnvSpec>().downloadBaseUrl.unset()
}
plugins.withType<WasmYarnPlugin> {
    extensions.getByType<WasmYarnRootEnvSpec>().downloadBaseUrl.unset()
}
subprojects {
    plugins.withType<BinaryenPlugin> {
        extensions.getByType<BinaryenEnvSpec>().downloadBaseUrl.unset()
    }
}
