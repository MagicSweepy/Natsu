package dev.natsu.smoke

import java.io.File
import java.util.zip.ZipFile

private const val PROGRAM = """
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
"""

private const val EXPECTED = "count natsu\n5050\n42"

fun main(args: Array<String>) {
    val buildDir = File(args[0]).absoluteFile
    val jdks = listOf("8", "21", "25")
        .mapNotNull { version -> resolveJdk(version, args.getOrElse(1 + listOf("8", "21", "25").indexOf(version)) { "" }) }
    val windows = System.getProperty("os.name").lowercase().contains("win")

    val work = File(buildDir, "smoke")
    work.deleteRecursively()
    work.mkdirs()
    val program = File(work, "features.nat").apply { writeText(PROGRAM) }
    val jar = File(work, "features.jar")

    val launcher = File(buildDir, "install/natsu/bin/natsu" + if (windows) ".bat" else "")
    check(launcher.isFile) { "installDist launcher not found: $launcher" }

    val verified = mutableListOf<String>()
    jdks.forEach { (version, home) ->
        val java = listOf("bin/java.exe", "bin/java").map { File(home, it) }.firstOrNull { it.isFile }
        if (java == null) {
            println("smokeTest: JDK $version not found at $home, skipped")
            return@forEach
        }
        val banner = run(home, windows, listOf(launcher.absolutePath, "--version"), "cli $version")
        check(banner.startsWith("natsu ")) { "unexpected CLI banner on JDK $version: $banner" }
        run(home, windows, listOf(launcher.absolutePath, "build", program.absolutePath, "--output=${jar.absolutePath}"), "build $version")
        val output = run(home, windows, listOf(java.absolutePath, "-jar", jar.absolutePath), "run $version")
        check(output == EXPECTED) { "smokeTest 'run $version' output mismatch:\n$output" }

        val header = ZipFile(jar).use { zip ->
            val entry = zip.getEntry("natsu/gen/smoke/Module.class")
            checkNotNull(entry) { "generated module class missing from ${jar.name}" }
            zip.getInputStream(entry).use { stream -> ByteArray(8).also { stream.read(it) } }
        }
        val major = ((header[6].toInt() and 0xff) shl 8) or (header[7].toInt() and 0xff)
        check(major == 52) { "generated class file major version is $major, expected 52" }
        verified += version
        println("smokeTest: JDK $version ok (class file 52, CLI + jar)")
    }

    if (verified.isEmpty()) {
        error(
            "no JDK found for the smoke test; pass -Pjdk8/-Pjdk21/-Pjdk25, set JDK8_HOME/JDK21_HOME/JDK25_HOME, " +
                "or let actions/setup-java provide JAVA_HOME_<version>_X64",
        )
    }
    println("smokeTest: verified JDK ${verified.joinToString(", ")}")
}

private fun resolveJdk(version: String, property: String): Pair<String, File>? {
    val candidates = listOf(
        property,
        System.getenv("JDK${version}_HOME").orEmpty(),
        System.getenv("JAVA_HOME_${version}_X64").orEmpty(),
        System.getenv("JAVA_HOME_$version").orEmpty(),
    )
    val home = candidates.map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
    return version to File(home).absoluteFile
}

private fun run(home: File, windows: Boolean, command: List<String>, name: String): String {
    val full = if (windows && command.first().endsWith(".bat")) listOf("cmd.exe", "/c") + command else command
    val builder = ProcessBuilder(full).redirectErrorStream(true)
    builder.environment()["JAVA_HOME"] = home.absolutePath
    val process = builder.start()
    val output = process.inputStream.bufferedReader(Charsets.UTF_8).readText()
    val code = process.waitFor()
    check(code == 0) { "smokeTest '$name' failed (exit $code) with $home\n$output" }
    return output.replace("\r\n", "\n").trim()
}
