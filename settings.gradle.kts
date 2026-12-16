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
    }
}

rootProject.name = "syzygy"

include(":syzygy")
include(":syzygy-projection")
include(":syzygy-compiler")
include(":sample")

// Resolve the Gradle plugin's compiler and runtime dependencies from this checkout.
includeBuild(".")
