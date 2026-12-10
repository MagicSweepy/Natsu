package dev.natsu.backend

import dev.natsu.test.TestPlatform
import org.objectweb.asm.ClassReader
import org.objectweb.asm.util.CheckClassAdapter
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.Test
import kotlin.test.assertTrue

class JvmVerificationTest {
    @Test
    fun `verifies the hello world example`() {
        verify("helloworld", TestPlatform.compileJvm(TestPlatform.example("helloworld")))
    }

    @Test
    fun `verifies handlers closures inheritance and state`() {
        verify(
            "features",
            TestPlatform.compileJvm(
                """
                namespace demo

                effect ask {
                  def ask(): Int
                }

                trait Base {
                  def name(): String = "base"
                }

                open class Parent(let x: Int) {
                  open def describe(): String = "parent"
                }

                class Child(x: Int, let y: Int) :: Parent(x), Base {
                  override def describe(): String = super.describe() + " child"
                  override def name(): String = "child"
                }

                def twice(f: (Int) -> Int, value: Int): Int = f(f(value))

                def counter(): Int = {
                  let count by state(initial = 0)
                  count = count + 1
                  count
                }

                def main(): Unit @io = {
                  let add = (x: Int) => x + 1
                  println("${'$'}{twice(add, 1)}")
                  let child = Child(1, 2)
                  println(child.describe())
                  println(child.name())
                  let direct = handle {
                    ask()
                  } with {
                    ask() -> resume(41)
                  }
                  println("${'$'}direct")
                  println("${'$'}{counter()}")
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun `verifies exceptions lazy values and effects in methods`() {
        verify(
            "exceptions",
            TestPlatform.compileJvm(
                """
                namespace demo

                effect choose {
                  def choose(): Int
                }

                class Box(let value: Int) {
                  def doubled(): Int =
                    handle {
                      choose()
                    } with {
                      choose() -> resume(value * 2)
                    }
                }

                def risky(): Int = throw "boom"

                def main(): Unit @io = {
                  lazy let cached: Int = { 1 + 2 }
                  println("${'$'}cached")
                  let value = catch {
                    risky()
                  } with {
                    message -> 7
                  }
                  println("${'$'}value")
                  println("${'$'}{Box(21).doubled()}")
                }
                """.trimIndent(),
            ),
        )
    }

    private fun verify(name: String, classes: Map<String, ByteArray>) {
        require(classes.isNotEmpty()) { "$name produced no classes" }
        val loader = MemoryClassLoader(classes)
        classes.forEach { (internal, bytes) ->
            val log = StringWriter()
            CheckClassAdapter.verify(ClassReader(bytes), loader, false, PrintWriter(log))
            assertTrue(log.toString().isBlank(), "$name/$internal failed verification:\n$log")
        }
    }

    private class MemoryClassLoader(classes: Map<String, ByteArray>) :
        ClassLoader(JvmVerificationTest::class.java.classLoader) {
        private val bytes = classes.mapKeys { (internal, _) -> internal.replace('/', '.') }

        override fun findClass(name: String): Class<*> {
            val data = bytes[name] ?: throw ClassNotFoundException(name)
            return defineClass(name, data, 0, data.size)
        }
    }
}
