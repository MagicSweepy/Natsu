import java.util.zip.ZipFile
import org.gradle.api.tasks.PathSensitivity
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

group = "dev.natsu"
version = "0.0.1"

layout.buildDirectory.set(layout.projectDirectory.dir("build/gradle"))

extensions.configure<KotlinJvmProjectExtension> {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_1_8)
        javaParameters.set(true)
        freeCompilerArgs.add("-Xjsr305=strict")
        if (JavaVersion.current().majorVersion.toInt() >= 9) {
            freeCompilerArgs.add("-Xjdk-release=1.8")
        }
    }
}

extensions.configure<JavaPluginExtension> {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

dependencies {
    implementation(libs.asm)
    implementation(libs.opkode.core)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.asm.util)
    testRuntimeOnly(libs.junit.platform.launcher)
}

configurations.configureEach {
    // opkode is built against Kotlin 2.4.21; keep this project's stdlib at its pinned compiler version.
    resolutionStrategy.force("org.jetbrains.kotlin:kotlin-stdlib:${libs.versions.kotlin.get()}")
}

application {
    mainClass.set("dev.natsu.command.MainKt")
    applicationDefaultJvmArgs = listOf("-Dfile.encoding=UTF-8")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    jvmArgs("-Dfile.encoding=UTF-8")
    // TextMateGrammarTest reads the editor grammars directly, so rerun tests when they change.
    inputs.dir(layout.projectDirectory.dir("editors")).withPathSensitivity(PathSensitivity.RELATIVE)
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

val smokeFeatures = """
    namespace smoke

    trait Greeter {
      def greet(name: String): String = "hello ${'$'}name"
    }

    effect ask {
      def ask(): Int
    }

    class Counter(let start: Int) :: Greeter {
      override def greet(name: String): String = "count ${'$'}name"
      def value(): Int = start
    }

    def sumLoop(n: Int): Int = {
      let total by state(initial = 0)
      tailrec def go(k: Int): Int = if (k <= 0) total else { total = total + k; go(k - 1) }
      go(n)
    }

    def answer(): Int =
      handle {
        ask() + 1
      } with {
        ask() -> resume(41)
      }

    def main(): Unit @io = {
      let counter = Counter(2)
      println(counter.greet("natsu"))
      println("${'$'}{sumLoop(100)}")
      println("${'$'}{answer()}")
    }
""".trimIndent()

val smokeJdks = mapOf(
    "8" to (providers.gradleProperty("jdk8").orNull ?: System.getenv("JDK8_HOME")),
    "21" to (providers.gradleProperty("jdk21").orNull ?: System.getenv("JDK21_HOME")),
    "25" to (providers.gradleProperty("jdk25").orNull ?: System.getenv("JDK25_HOME")),
)

tasks.register("smokeTest") {
    group = "verification"
    description = "Runs the CLI, the generated jar and class file checks on JDK 8/21/25 " +
        "(pass -Pjdk8=/-Pjdk21=/-Pjdk25= or set JDK8_HOME/JDK21_HOME/JDK25_HOME)."
    dependsOn("installDist")
    notCompatibleWithConfigurationCache("smoke launches external JVMs and inspects generated jars")

    doLast {
        val windows = System.getProperty("os.name").lowercase().contains("win")
        val buildDir = layout.buildDirectory.get().asFile
        val work = File(buildDir, "smoke").apply {
            deleteRecursively()
            mkdirs()
        }
        val launcher = File(File(buildDir, "install/natsu/bin"), if (windows) "natsu.bat" else "natsu")
        check(launcher.isFile) { "installDist launcher not found: $launcher" }

        val program = File(work, "features.nat").apply { writeText(smokeFeatures) }
        val jar = File(work, "features.jar")
        val expected = "count natsu\n5050\n42"

        fun run(javaHome: File, command: List<String>, name: String): String {
            val full = if (windows && command.first().endsWith(".bat")) listOf("cmd.exe", "/c") + command else command
            val builder = ProcessBuilder(full).directory(projectDir).redirectErrorStream(true)
            builder.environment()["JAVA_HOME"] = javaHome.absolutePath
            val process = builder.start()
            val output = process.inputStream.bufferedReader(Charsets.UTF_8).readText()
            val code = process.waitFor()
            check(code == 0) { "smokeTest '$name' failed (exit $code) with $javaHome\n$output" }
            return output.replace("\r\n", "\n").trim()
        }

        fun javaExecutable(home: File): File =
            File(home, "bin/java.exe").takeIf { it.isFile } ?: File(home, "bin/java")

        val verified = mutableListOf<String>()
        smokeJdks.forEach { (version, path) ->
            val home = path?.takeIf { it.isNotBlank() }?.let(::File)
            if (home == null || !javaExecutable(home).isFile) {
                logger.lifecycle("smokeTest: JDK $version not found (set -Pjdk$version=... or JDK${version}_HOME), skipped")
                return@forEach
            }
            val versionText = run(home, listOf(launcher.absolutePath, "--version"), "cli $version")
            check(versionText.startsWith("natsu ")) { "unexpected CLI banner on JDK $version: $versionText" }
            run(home, listOf(launcher.absolutePath, "build", program.absolutePath, "--output=${jar.absolutePath}"), "build $version")
            val output = run(home, listOf(javaExecutable(home).absolutePath, "-jar", jar.absolutePath), "run $version")
            check(output == expected) { "smokeTest 'run $version' output mismatch:\n$output" }

            val header = ZipFile(jar).use { zip ->
                val entry = zip.getEntry("natsu/gen/smoke/Module.class")
                checkNotNull(entry) { "generated module class missing from ${jar.name}" }
                zip.getInputStream(entry).use { stream ->
                    byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0).also { bytes -> stream.read(bytes) }
                }
            }
            val major = ((header[6].toInt() and 0xff) shl 8) or (header[7].toInt() and 0xff)
            check(major == 52) { "generated class file major version is $major, expected 52" }
            verified += version
            logger.lifecycle("smokeTest: JDK $version ok (class file 52, CLI + jar)")
        }
        check(verified.isNotEmpty()) {
            "no JDK found for the smoke test; pass -Pjdk8/ -Pjdk21/ -Pjdk25 or set JDK8_HOME/JDK21_HOME/JDK25_HOME"
        }
        logger.lifecycle("smokeTest: verified JDK ${verified.joinToString(", ")}")
    }
}