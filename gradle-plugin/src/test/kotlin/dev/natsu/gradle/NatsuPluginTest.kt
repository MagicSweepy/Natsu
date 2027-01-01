package dev.natsu.gradle

import org.gradle.testkit.runner.GradleRunner
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NatsuPluginTest {
    @Test
    fun `builds a runnable jar from src main natsu`() {
        val directory = Files.createTempDirectory("natsu-plugin-test").toFile()
        try {
            File(directory, "settings.gradle.kts").writeText("rootProject.name = \"sample\"")
            File(directory, "build.gradle.kts").writeText(
                """
                plugins {
                    id("dev.natsu")
                }

                version = "1.0"
                """.trimIndent(),
            )
            val source = File(directory, "src/main/natsu/Main.nat")
            source.parentFile.mkdirs()
            source.writeText(
                """
                namespace sample

                using natsu.collection.{listOf}

                def main(): Unit @io = println("${'$'}{listOf(1, 2)}")
                """.trimIndent(),
            )

            GradleRunner.create()
                .withProjectDir(directory)
                .withArguments("build", "--stacktrace")
                .withPluginClasspath()
                .build()

            val jar = File(directory, "build/libs/sample-1.0.jar")
            assertTrue(jar.isFile, "expected executable jar at ${jar.path}")
            assertEquals("Cons(1, Cons(2, Nil))\n", runJar(jar).replace("\r\n", "\n"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `uses source roots from natsu toml`() {
        val directory = Files.createTempDirectory("natsu-plugin-config").toFile()
        try {
            File(directory, "settings.gradle.kts").writeText("rootProject.name = \"configured\"")
            File(directory, "build.gradle.kts").writeText(
                """
                plugins {
                    id("dev.natsu")
                }

                version = "1.0"
                """.trimIndent(),
            )
            File(directory, "natsu.toml").writeText(
                """
                name = "configured"
                source-roots = ["src/natsu"]
                """.trimIndent(),
            )
            val source = File(directory, "src/natsu/Main.nat")
            source.parentFile.mkdirs()
            source.writeText(
                """
                namespace configured

                def main(): Unit @io = println("configured")
                """.trimIndent(),
            )

            GradleRunner.create()
                .withProjectDir(directory)
                .withArguments("build", "--stacktrace")
                .withPluginClasspath()
                .build()

            val jar = File(directory, "build/libs/configured-1.0.jar")
            assertTrue(jar.isFile, "expected executable jar at ${jar.path}")
            assertEquals("configured\n", runJar(jar).replace("\r\n", "\n"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `uses dependency roots from natsu toml`() {
        val directory = Files.createTempDirectory("natsu-plugin-dependencies").toFile()
        try {
            File(directory, "settings.gradle.kts").writeText("rootProject.name = \"configured\"")
            File(directory, "build.gradle.kts").writeText(
                """
                plugins {
                    id("dev.natsu")
                }

                version = "1.0"
                """.trimIndent(),
            )
            File(directory, "natsu.toml").writeText(
                """
                name = "configured"
                source-roots = ["src/natsu"]
                dependencies = ["shared"]
                """.trimIndent(),
            )
            val shared = File(directory, "shared/shared/Shared.nat")
            shared.parentFile.mkdirs()
            shared.writeText(
                """
                namespace shared

                def helper(): String = "from dependency"
                """.trimIndent(),
            )
            val source = File(directory, "src/natsu/Main.nat")
            source.parentFile.mkdirs()
            source.writeText(
                """
                namespace configured

                using shared.helper

                def main(): Unit @io = println(helper())
                """.trimIndent(),
            )

            GradleRunner.create()
                .withProjectDir(directory)
                .withArguments("build", "--stacktrace")
                .withPluginClasspath()
                .build()

            val jar = File(directory, "build/libs/configured-1.0.jar")
            assertTrue(jar.isFile, "expected executable jar at ${jar.path}")
            assertEquals("from dependency\n", runJar(jar).replace("\r\n", "\n"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `reports natsu diagnostics`() {
        val directory = Files.createTempDirectory("natsu-plugin-error").toFile()
        try {
            File(directory, "settings.gradle.kts").writeText("rootProject.name = \"broken\"")
            File(directory, "build.gradle.kts").writeText("plugins { id(\"dev.natsu\") }")
            val source = File(directory, "src/main/natsu/Main.nat")
            source.parentFile.mkdirs()
            source.writeText(
                """
                namespace broken

                def main(): Unit @io = missing()
                """.trimIndent(),
            )

            val result = GradleRunner.create()
                .withProjectDir(directory)
                .withArguments("compileNatsu")
                .withPluginClasspath()
                .buildAndFail()

            assertTrue(result.output.contains("Unknown name 'missing'"), result.output)
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun runJar(jar: File): String {
        val home = File(System.getProperty("java.home"))
        val java = listOf(File(home, "bin/java.exe"), File(home, "bin/java")).firstOrNull { it.isFile }
            ?: error("java executable not found in ${home.path}")
        val process = ProcessBuilder(java.absolutePath, "-jar", jar.absolutePath)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader(Charsets.UTF_8).readText()
        val exit = process.waitFor()
        assertEquals(0, exit, output)
        return output
    }
}
