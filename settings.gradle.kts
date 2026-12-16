pluginManagement {
    includeBuild("syzygy-gradle-plugin")

    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

@Suppress("UnstableApiUsage")
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()

        // Kotlin's Wasm tools are distributed as archives outside Maven Central.
        fun tool(group: String, module: String, base: String, pattern: String) {
            ivy {
                url = uri(base)
                patternLayout { artifact(pattern) }
                metadataSources { artifact() }
                content { includeModule(group, module) }
            }
        }
        tool("org.nodejs", "node", "https://nodejs.org/dist",
            "v[revision]/[artifact](-v[revision]-[classifier]).[ext]")
        tool("com.yarnpkg", "yarn", "https://github.com/yarnpkg/yarn/releases/download",
            "v[revision]/[artifact](-v[revision]).[ext]")
        tool("com.github.webassembly", "binaryen", "https://github.com/WebAssembly/binaryen/releases/download",
            "version_[revision]/binaryen-version_[revision]-[classifier].[ext]")
    }
}

rootProject.name = "syzygy"

include(":syzygy")
include(":syzygy-projection")
include(":syzygy-compiler")
include(":sample")
include(":sample:shared")
include(":sample:iosApp")

// Resolve the Gradle plugin's compiler and runtime dependencies from this checkout.
includeBuild(".")
