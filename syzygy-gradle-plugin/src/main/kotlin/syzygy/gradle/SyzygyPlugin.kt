package syzygy.gradle

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilerPluginSupportPlugin
import org.jetbrains.kotlin.gradle.plugin.SubpluginArtifact
import org.jetbrains.kotlin.gradle.plugin.SubpluginOption

class SyzygyPlugin : KotlinCompilerPluginSupportPlugin {
    private val syzygyVersion = checkNotNull(SyzygyPlugin::class.java.`package`.implementationVersion) {
        "The Syzygy Gradle plugin JAR is missing its version."
    }

    override fun apply(target: Project) {
        // Watch for the source set so the plugin can be applied before or after Kotlin.
        target.configurations.configureEach { configuration ->
            val addRuntime = when (configuration.name) {
                "commonMainImplementation" -> true
                "implementation" -> !target.pluginManager.hasPlugin("org.jetbrains.kotlin.multiplatform")
                else -> false
            }
            if (addRuntime) {
                configuration.dependencies.add(target.dependencies.create("syzygy:syzygy-projection:$syzygyVersion"))
            }
        }
    }

    override fun getCompilerPluginId() = "syzygy.compiler"

    override fun getPluginArtifact() = SubpluginArtifact(
        groupId = "io.github.japplin.syzygy",
        artifactId = "syzygy-compiler",
        version = syzygyVersion,
    )

    override fun isApplicable(kotlinCompilation: KotlinCompilation<*>) = true

    override fun applyToCompilation(
        kotlinCompilation: KotlinCompilation<*>,
    ): Provider<List<SubpluginOption>> {
        val project = kotlinCompilation.target.project
        for (id in listOf("dev.zacsweers.metro", "org.jetbrains.kotlin.plugin.compose")) {
            if (!project.pluginManager.hasPlugin(id)) {
                throw GradleException("Apply the '$id' plugin to $project to enable @ContributesProjection.")
            }
        }

        // Syzygy adds bindings before Metro merges the graph. Metro orders itself before Compose.
        kotlinCompilation.compileTaskProvider.configure { task ->
            task.compilerOptions.freeCompilerArgs.add(
                "-Xcompiler-plugin-order=syzygy.compiler>dev.zacsweers.metro.compiler",
            )
        }
        return project.provider { emptyList() }
    }
}
