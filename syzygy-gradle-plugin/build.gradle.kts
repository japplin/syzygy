plugins {
    `java-gradle-plugin`
    alias(libs.plugins.kotlin.jvm)
}

group = "io.github.japplin.syzygy"
version = libs.versions.syzygy.get()

kotlin { jvmToolchain(21) }

dependencies {
    compileOnly(libs.kotlin.gradle.plugin.api)
}

gradlePlugin {
    plugins {
        create("syzygy") {
            id = "syzygy"
            implementationClass = "syzygy.gradle.SyzygyPlugin"
        }
    }
}

tasks.jar {
    manifest.attributes("Implementation-Version" to project.version)
}
