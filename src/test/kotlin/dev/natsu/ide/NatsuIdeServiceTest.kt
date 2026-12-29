package dev.natsu.ide

import dev.natsu.compiler.NatsuCompiler
import dev.natsu.scope.ModuleCatalog
import dev.natsu.scope.ModuleExport
import dev.natsu.scope.SymbolKind
import dev.natsu.source.SourceFile
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NatsuIdeServiceTest {
    @Test
    fun `lists document symbols recursively`() {
        val source = SourceFile(
            "test.nat",
            """
                namespace app

                effect ask {
                  def askValue(): Int
                }

                enum Option[A] {
                  case None
                  case Some(value: A)

                  def map[B](f: (A) -> B @pure): Option[B] @pure = None
                }

                object OptionFunctor {
                  def map[A, B](fa: Option[A], f: (A) -> B @pure): Option[B] @pure = fa.map(f)
                }

                def main(): Unit @io = ()
            """.trimIndent(),
        )

        val symbols = NatsuIdeService().documentSymbols(source)

        assertEquals(listOf("app", "ask", "Option", "OptionFunctor", "main"), symbols.map { it.name })
        assertEquals(IdeSymbolKind.NAMESPACE, symbols[0].kind)
        assertEquals(IdeSymbolKind.EFFECT, symbols[1].kind)
        assertEquals(listOf("askValue"), symbols[1].children.map { it.name })
        assertEquals(IdeSymbolKind.ENUM, symbols[2].kind)
        assertEquals(listOf("None", "Some", "map"), symbols[2].children.map { it.name })
        assertEquals(IdeSymbolKind.ENUM_CASE, symbols[2].children[1].kind)
        assertEquals(IdeSymbolKind.OBJECT, symbols[3].kind)
        assertEquals(listOf("map"), symbols[3].children.map { it.name })
        assertEquals(IdeSymbolKind.FUNCTION, symbols[4].kind)
    }

    @Test
    fun `records type references`() {
        val text = """
            namespace app

            enum Color {
              case Red
            }

            def identity(value: Color): Color = value
        """.trimIndent()
        val source = SourceFile("test.nat", text)
        val loaded = NatsuCompiler { namespace ->
            if (namespace == "app") listOf(source) else emptyList()
        }.load(source)
        val service = NatsuIdeService()
        val definition = service.definitions(loaded.root!!, "Color").first()
        val usages = service.usages(loaded, definition)

        assertTrue(usages.any { it.file.endsWith("test.nat") })
    }

    @Test
    fun `lists implicit self in extension completions`() {
        val text = """
            namespace app

            def String.exclaim(): String = se
        """.trimIndent()
        val source = SourceFile("app.nat", text)
        val completions = NatsuIdeService().localCompletions(source, text.lastIndexOf("se") + 2)

        assertTrue(completions.any { it.name == "self" && it.kind == IdeSymbolKind.PARAMETER })
    }

    @Test
    fun `lists implicit it in trailing lambda completions`() {
        val text = """
            namespace app

            def use(f: (Int) -> Int): Int = f(1)

            def main(): Int = use { it + 1 }
        """.trimIndent()
        val source = SourceFile("app.nat", text)
        val completions = NatsuIdeService().localCompletions(source, text.indexOf("it + 1"))

        assertTrue(completions.any { it.name == "it" && it.kind == IdeSymbolKind.PARAMETER })
    }

    @Test
    fun `lists local completions from enclosing scope`() {
        val text = """
            namespace app

            def main[A](limit: A): A = {
              let count = 1
              limit
            }
        """.trimIndent()
        val source = SourceFile("test.nat", text)
        val completions = NatsuIdeService().localCompletions(source, text.lastIndexOf("limit"))

        assertTrue(completions.any { it.name == "limit" && it.kind == IdeSymbolKind.PARAMETER })
        assertTrue(completions.any { it.name == "count" && it.kind == IdeSymbolKind.VALUE })
        assertTrue(completions.any { it.name == "A" && it.kind == IdeSymbolKind.TYPE })
    }

    @Test
    fun `loads stdlib source module with sibling files`() {
        val rootDirectory = File("src/main/resources/stdlib").absoluteFile
        val monad = File(rootDirectory, "natsu/Monad.nat")
        val loaded = NatsuCompiler.forDirectory(rootDirectory)
            .load(SourceFile(monad.absolutePath, monad.readText()), includeModuleFiles = true)
        val definitions = loaded.root?.let { NatsuIdeService().definitions(it, "Applicative") } ?: emptyList()

        assertTrue(loaded.root != null, loaded.diagnostics.toString())
        assertTrue(definitions.any { File(it.file).name == "Applicative.nat" })
        val definition = definitions.first { File(it.file).name == "Applicative.nat" }
        val targetText = File(definition.file).readText()
        assertTrue(definition.span.end <= targetText.length)
        assertTrue(targetText.substring(definition.span.start, definition.span.end).contains("Applicative"))
    }

    @Test
    fun `loads sibling files of a module and maps definitions`() {
        val directory = Files.createTempDirectory("natsu-module").toFile()
        try {
            val moduleDirectory = File(directory, "sample").apply { mkdirs() }
            val first = File(moduleDirectory, "First.nat")
            val second = File(moduleDirectory, "Second.nat")
            val use = File(moduleDirectory, "Use.nat")
            first.writeText("namespace sample\n\ntrait First { def first(): Unit }\n")
            second.writeText("namespace sample\n\ntrait Second { def second(): Unit }\n")
            use.writeText("namespace sample\n\ndef use(value: Second): Unit = ()\n")
            val loaded = NatsuCompiler.forDirectory(directory)
                .load(SourceFile(use.absolutePath, use.readText()), includeModuleFiles = true)
            val definition = NatsuIdeService().definitions(loaded.root!!, "Second").first()

            assertEquals(second.absolutePath, definition.file)
            assertTrue(definition.span.end <= second.length())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `maps diagnostics from merged module files back to source files`() {
        val directory = Files.createTempDirectory("natsu-module-diagnostics").toFile()
        try {
            val moduleDirectory = File(directory, "sample").apply { mkdirs() }
            File(moduleDirectory, "First.nat").writeText("namespace sample\n\ntrait First { def first(): Unit }\n")
            val bad = File(moduleDirectory, "Bad.nat")
            bad.writeText("namespace sample\n\ndef bad(): Missing = ()\n")
            val use = File(moduleDirectory, "Use.nat")
            use.writeText("namespace sample\n\ndef use(value: First): Unit = ()\n")
            val loaded = NatsuCompiler.forDirectory(directory)
                .load(SourceFile(use.absolutePath, use.readText()), includeModuleFiles = true)
            val group = loaded.diagnostics.firstOrNull { File(it.source.path).name == "Bad.nat" }

            assertTrue(group != null)
            assertTrue(group!!.diagnostics.any { it.message.contains("Missing") })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `finds usages across project files`() {
        val directory = Files.createTempDirectory("natsu-usages").toFile()
        try {
            val libText = """
                namespace lib

                def helper(): Unit = ()
            """.trimIndent()
            val appText = """
                namespace app

                using lib.helper

                def main(): Unit @io = helper()
            """.trimIndent()
            File(directory, "lib.nat").writeText(libText)
            File(directory, "app.nat").writeText(appText)
            val loaded = NatsuCompiler.forDirectory(directory)
                .load(SourceFile(File(directory, "app.nat").absolutePath, appText))
            val service = NatsuIdeService()
            val definition = service.definitions(loaded.root!!, "helper").first()
            val usages = service.usagesInProject(directory, definition)

            assertTrue(usages.any { File(it.file).name == "app.nat" })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `records instance member references`() {
        val text = """
            namespace app

            class Box(public let value: Int) {
              def get(): Int = value
            }

            def main(): Int = {
              let box = Box(1)
              box.get()
            }
        """.trimIndent()
        val source = SourceFile("test.nat", text)
        val loaded = NatsuCompiler { namespace ->
            if (namespace == "app") listOf(source) else emptyList()
        }.load(source)
        val service = NatsuIdeService()
        val definition = service.definitions(loaded.root!!, "get").first()
        val usages = service.usages(loaded, definition)

        assertTrue(usages.any { it.file == "test.nat" })
    }

    @Test
    fun `records qualified type references`() {
        val lib = SourceFile(
            "lib.nat",
            """
                namespace lib

                enum Color {
                  case Red
                }
            """.trimIndent(),
        )
        val appText = """
            namespace app

            using lib.{Color}

            def identity(value: lib.Color): lib.Color = value
        """.trimIndent()
        val app = SourceFile("app.nat", appText)
        val loaded = NatsuCompiler { namespace ->
            when (namespace) {
                "lib" -> listOf(lib)
                "app" -> listOf(app)
                else -> emptyList()
            }
        }.load(app)
        val service = NatsuIdeService()
        val definition = service.definitions(loaded.root!!, "Color").first()
        val usages = service.usages(loaded, definition)

        assertTrue(usages.any { it.file.endsWith("app.nat") })
    }

    @Test
    fun `records member references`() {
        val text = """
            namespace app

            object Math {
              def twice(value: Int): Int = value + value
            }

            def main(): Int = Math.twice(2)
        """.trimIndent()
        val source = SourceFile("test.nat", text)
        val loaded = NatsuCompiler { namespace ->
            if (namespace == "app") listOf(source) else emptyList()
        }.load(source)
        val service = NatsuIdeService()
        val definition = service.definitions(loaded.root!!, "twice").first()
        val usages = service.usages(loaded, definition)

        assertTrue(usages.any { it.file == "test.nat" })
    }

    @Test
    fun `lists local definitions and usages`() {
        val text = """
            namespace app

            def main(limit: Int): Int = {
              let count = 1
              count + limit
            }
        """.trimIndent()
        val source = SourceFile("test.nat", text)
        val service = NatsuIdeService()
        val offset = text.lastIndexOf("count")
        val definitions = service.localDefinitions(source, offset)
        assertTrue(definitions.any { it.name == "count" && it.kind == IdeSymbolKind.VALUE })
        assertTrue(definitions.any { it.name == "limit" && it.kind == IdeSymbolKind.PARAMETER })
        val loaded = NatsuCompiler { namespace ->
            if (namespace == "app") listOf(source) else emptyList()
        }.load(source)
        val usages = service.usages(loaded, definitions.first { it.name == "count" })
        assertTrue(usages.any { it.file == "test.nat" })
    }

    @Test
    fun `lists local document completions`() {
        val source = SourceFile(
            "test.nat",
            """
                namespace app

                def calculate(value: Int): Int = value
            """.trimIndent(),
        )
        val completions = NatsuIdeService().documentCompletions(source)
        assertTrue(completions.any { it.name == "calculate" && it.kind == IdeSymbolKind.FUNCTION })
    }

    @Test
    fun `lists visible symbols from module scope`() {
        val sources = mapOf(
            "lib" to """
                namespace lib

                def helper(): Unit = ()
            """.trimIndent(),
            "app" to """
                namespace app

                using lib.helper

                enum Color {
                  case Red
                  case Blue
                }

                def main(): Unit @io = helper()
            """.trimIndent(),
        )
        val compiler = NatsuCompiler { namespace ->
            listOfNotNull(sources[namespace]?.let { SourceFile("$namespace.nat", it) })
        }
        val loaded = compiler.load(SourceFile("app.nat", sources.getValue("app")))
        val symbols = NatsuIdeService().visibleSymbols(loaded.root!!)

        assertTrue(symbols.any { it.name == "main" && it.kind == IdeSymbolKind.FUNCTION })
        assertTrue(symbols.any { it.name == "helper" && it.kind == IdeSymbolKind.FUNCTION })
        assertTrue(symbols.any { it.name == "Color" && it.kind == IdeSymbolKind.ENUM })
        assertTrue(symbols.any { it.name == "Red" && it.kind == IdeSymbolKind.CONSTRUCTOR })

        val definitions = NatsuIdeService().definitions(loaded.root!!, "helper")
        assertTrue(definitions.any { it.file.endsWith("lib.nat") && it.kind == IdeSymbolKind.FUNCTION })

        val usage = NatsuIdeService().usages(loaded, definitions.first())
        assertTrue(usage.any { it.file.endsWith("app.nat") })
    }

    @Test
    fun `project index caches usages and invalidates changed sources`() {
        val directory = Files.createTempDirectory("natsu-index").toFile()
        try {
            val lib = File(directory, "lib.nat")
            val app = File(directory, "app.nat")
            lib.writeText("namespace lib\n\ndef helper(): Unit = ()\n")
            app.writeText(
                """
                namespace app

                using lib.helper

                def main(): Unit = helper()
                """.trimIndent(),
            )
            val service = NatsuIdeService()
            val loaded = NatsuCompiler.forDirectory(directory)
                .load(SourceFile(lib.absolutePath, lib.readText()))
            val definition = service.definitions(loaded.root!!, "helper").first()
            val index = NatsuProjectIndex(directory)

            assertEquals(1, index.usages(definition).size)
            val builds = index.rebuildCount
            assertEquals(1, index.usages(definition).size)
            assertEquals(builds, index.rebuildCount)

            app.writeText(
                """
                namespace app

                using lib.helper

                def main(): Unit = {
                  helper()
                  helper()
                }
                """.trimIndent(),
            )
            assertEquals(2, index.usages(definition).size)
            assertEquals(builds + 1, index.rebuildCount)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `lists receiver members from inferred local type`() {
        val text = """
            namespace app

            class Box(let value: Int) {
              def get(): Int = value
            }

            def main(): Unit = {
              let box = Box(1)
              box.__member_probe__
            }
        """.trimIndent()
        val source = SourceFile("app.nat", text)
        val loaded = NatsuCompiler { namespace ->
            if (namespace == "app") listOf(source) else emptyList()
        }.load(source, keepTypeErrors = true)
        val offset = text.indexOf("__member_probe__")
        val completions = NatsuIdeService().memberCompletions(loaded.root!!, offset)

        assertTrue(completions.any { it.name == "get" && it.kind == IdeSymbolKind.FUNCTION })
        assertTrue(completions.any { it.name == "value" && it.kind == IdeSymbolKind.VALUE })
    }

    @Test
    fun `lists members of imported types`() {
        val lib = SourceFile(
            "lib.nat",
            """
                namespace lib

                class Box(let value: Int) {
                  def get(): Int = value
                }
            """.trimIndent(),
        )
        val appText = """
            namespace app

            using lib.Box

            def main(): Unit = {
              let box = Box(1)
              box.__member_probe__
            }
        """.trimIndent()
        val app = SourceFile("app.nat", appText)
        val loaded = NatsuCompiler { namespace ->
            when (namespace) {
                "lib" -> listOf(lib)
                "app" -> listOf(app)
                else -> emptyList()
            }
        }.load(app, keepTypeErrors = true)
        val completions = NatsuIdeService().memberCompletions(loaded.root!!, appText.indexOf("__member_probe__"))

        assertTrue(completions.any { it.name == "get" })
        assertTrue(completions.any { it.name == "value" })
    }

    @Test
    fun `lists extension methods in receiver completions`() {
        val text = """
            namespace app

            def String.exclaim(): String = self + "!"

            def main(): Unit = {
              let text = "hi"
              text.__member_probe__
            }
        """.trimIndent()
        val source = SourceFile("app.nat", text)
        val loaded = NatsuCompiler { namespace ->
            if (namespace == "app") listOf(source) else emptyList()
        }.load(source, keepTypeErrors = true)
        val service = NatsuIdeService()
        val completions = service.memberCompletions(loaded.root!!, text.indexOf("__member_probe__"))

        assertTrue(completions.any { it.name == "exclaim" && it.kind == IdeSymbolKind.FUNCTION })
        assertFalse(service.visibleSymbols(loaded.root!!).any { it.name == "exclaim" })
    }

    @Test
    fun `lists imported extension methods in receiver completions`() {
        val lib = SourceFile(
            "lib.nat",
            """
                namespace lib

                def String.exclaim(): String = self + "!"
            """.trimIndent(),
        )
        val appText = """
            namespace app

            using lib.*

            def main(): Unit = {
              let text = "hi"
              text.__member_probe__
            }
        """.trimIndent()
        val app = SourceFile("app.nat", appText)
        val loaded = NatsuCompiler { namespace ->
            when (namespace) {
                "lib" -> listOf(lib)
                "app" -> listOf(app)
                else -> emptyList()
            }
        }.load(app, keepTypeErrors = true)
        val completions = NatsuIdeService().memberCompletions(loaded.root!!, appText.indexOf("__member_probe__"))

        assertTrue(completions.any { it.name == "exclaim" && it.kind == IdeSymbolKind.FUNCTION })
    }

    @Test
    fun `lists type completions and import candidates`() {
        val source = SourceFile(
            "app.nat",
            """
                namespace app

                enum Color {
                  case Red
                }

                def main(): Unit = ()
            """.trimIndent(),
        )
        val loaded = NatsuCompiler { namespace ->
            if (namespace == "app") listOf(source) else emptyList()
        }.load(source)
        val service = NatsuIdeService()
        val types = service.visibleTypeSymbols(loaded.root!!)

        assertTrue(types.any { it.name == "Color" && it.kind == IdeSymbolKind.ENUM })
        assertTrue(types.any { it.name == "Int" && it.kind == IdeSymbolKind.TYPE })
        assertTrue(types.any { it.name == "List" })
        assertFalse(types.any { it.name == "main" })

        val annotated = SourceFile("types.nat", "namespace app\n\ndef use(value: Col): Unit = ()")
        assertTrue(service.isTypeContext(annotated, annotated.text.indexOf("Col") + 3))
        val expression = SourceFile("value.nat", "namespace app\n\ndef main(): Unit = main")
        assertFalse(service.isTypeContext(expression, expression.text.length))

        val catalog = object : ModuleCatalog {
            override fun namespaces(): List<String> = listOf("lib")

            override fun exports(namespace: String): List<ModuleExport> = listOf(
                ModuleExport(namespace, "helper", SymbolKind.FUNCTION),
                ModuleExport(namespace, "Thing", SymbolKind.CLASS),
            )
        }
        val imports = service.importCandidates(catalog, "app")
        assertTrue(imports.any { it.name == "helper" && it.detail == "lib" })
        val typeImports = service.importCandidates(catalog, "app", typesOnly = true)
        assertTrue(typeImports.any { it.name == "Thing" })
        assertFalse(typeImports.any { it.name == "helper" })
    }
}
