package syzygy.compiler

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.URLClassLoader
import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectionCompilerTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun generatedProjectionsAreDiscoveredEvenWithSameNamedFunctionsInTwoFeatures() {
        val feature = compile("Feature", common = true, checkMessages = { log ->
            assertTrue(log, "@ContributesProjection:" !in log)
        })
        val other = compile("OtherFeature")
        val app = compile("App", dependencies = listOf(feature, other), checkMessages = { log ->
            val warning = log.lines().single { "@ContributesProjection:" in it }
            assertTrue(log, "warning:" in warning && "Unused" in warning && "@PublishedApi" in warning)
        })
        val urls = listOf(app, feature, other).map { it.toURI().toURL() }.toTypedArray()
        URLClassLoader(urls, javaClass.classLoader).use {
            it.loadClass("consumer.AppKt").getMethod("exerciseProjections").invoke(null)
        }
    }

    @Test
    fun enumEntryWithItsOwnRuntimeClassWarnsAtTheProjection() {
        compile("EnumState", checkMessages = { log ->
            val warning = log.lines().single { "@ContributesProjection:" in it }
            assertTrue(log, "EnumState.kt" in warning && "warning:" in warning)
            assertTrue(log, "Mode.Custom" in warning && "Mode.Default" !in warning)
        })
    }

    @Test
    fun inaccessibleProjectionKeysHaveSourceDiagnostics() {
        val dependency = compile("ExternalState")
        compile("InaccessibleKeys", dependencies = listOf(dependency), errors = listOf(
            "PrivateState as a projection key because it is private",
            "Hidden as a projection key because it is private",
            "Outer.Inner.Nested as a projection key because its enclosing class Outer is private",
            "Container.Restricted as a projection key because it is protected",
            "InternalLeaf is internal to another module",
        ), checkMessages = { log ->
            val errors = log.lines().filter { "@ContributesProjection:" in it }
            assertEquals(log, 5, errors.size)
            assertTrue(log, errors.all { "InaccessibleKeys.kt" in it && "error:" in it && "public" in it })
        })
    }

    @Test
    fun memberAndLocalFunctionsHaveSourceDiagnostics() {
        compile("Nested", errors = listOf("top-level functions", "Move Nested", "Move Local"))
    }

    @Test
    fun aRejectedHierarchyCannotReserveKeysOrReplaceTheirOriginalOwner() {
        compile("Overlapping", errors = listOf("Duplicate projection"), checkMessages = { log ->
            val errors = log.lines().filter { "Duplicate projection" in it }
            assertEquals(log, 2, errors.size)
            assertTrue(log, errors.all { "for B in AppScope" in it && "also provided by FirstB" in it })
        })
    }

    @Test
    fun invalidDeclarationsHaveSourceDiagnostics() {
        compile("Invalid", errors = listOf(
            "must be @Composable", "returning Unit", "non-null, non-generic state",
            "optional Modifier", "Duplicate projection", "sealed hierarchy",
        ))
    }

    private fun compile(
        name: String,
        dependencies: List<File> = emptyList(),
        common: Boolean = false,
        errors: List<String> = emptyList(),
        checkMessages: (String) -> Unit = {},
    ): File {
        val output = temp.newFolder(name)
        val source = temp.newFile("$name.kt")
        source.writeText(requireNotNull(javaClass.getResource("/$name.kt")).readText())
        val plugins = System.getProperty("syzygy.plugins").split(File.pathSeparator)
        val classpath = listOf(System.getProperty("syzygy.classpath")) + dependencies.map { it.path }
        val platform = if (common) {
            val jvm = temp.newFile("Jvm.kt")
            jvm.writeText("package example")
            arrayOf("-Xmulti-platform", "-Xcommon-sources=${source.path}", jvm.path)
        } else emptyArray()
        val messages = ByteArrayOutputStream()
        val result = PrintStream(messages).use { stream ->
            K2JVMCompiler().exec(
                stream, "-Xverify-ir=error", "-no-stdlib", "-no-reflect", "-jvm-target", "17",
                "-module-name", name, "-classpath", classpath.joinToString(File.pathSeparator),
                "-P", "plugin:dev.zacsweers.metro.compiler:generate-classes-in-ir=true",
                *plugins.map { "-Xplugin=$it" }.toTypedArray(),
                "-Xcompiler-plugin-order=syzygy.compiler>dev.zacsweers.metro.compiler",
                "-Xcompiler-plugin-order=dev.zacsweers.metro.compiler>androidx.compose.compiler.plugins.kotlin",
                *platform, "-d", output.path, source.path,
            )
        }
        val log = messages.toString()
        assertEquals(log, if (errors.isEmpty()) ExitCode.OK else ExitCode.COMPILATION_ERROR, result)
        errors.forEach { message -> assertTrue(log, log.contains(message)) }
        checkMessages(log)
        return output
    }
}
