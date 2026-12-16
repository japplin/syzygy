plugins {
    alias(libs.plugins.kotlin.jvm)
}

group = "io.github.japplin.syzygy"
version = libs.versions.syzygy.get()

val compilePlugins = configurations.create("compilePlugins") { isTransitive = false }

kotlin {
    jvmToolchain(21)
    compilerOptions {
        optIn.add("org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi")
        optIn.add("org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI")
    }
}

dependencies {
    compileOnly(libs.kotlin.compiler)
    compileOnly(libs.metro.compiler)
    compilePlugins(libs.metro.compiler)
    compilePlugins(libs.kotlin.compose.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.compiler)
    testImplementation(project(":syzygy-projection"))
    testImplementation(libs.appstate.transform.testing)
}

tasks.test {
    // Load the extension from its packaged JAR in the same plugin classloader as Metro.
    classpath = classpath - sourceSets.main.get().output
    val plugins = files(tasks.named("jar"), compilePlugins)
    inputs.files(plugins).withPropertyName("compilerPlugins").withNormalizer(ClasspathNormalizer::class)
    maxHeapSize = "2g"
    doFirst {
        systemProperty("syzygy.plugins", plugins.asPath)
        systemProperty("syzygy.classpath", classpath.filter { it.isFile }.asPath)
    }
}
