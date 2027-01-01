package dev.natsu.intellij

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.command.undo.UndoManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.psi.PsiElement
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.containers.MultiMap

class NatsuRenameTest : BasePlatformTestCase() {
    fun testRenamesDeclarationAndUsages() {
        val code = """
            namespace app

            def hello(): Unit = ()

            def main(): Unit = hello()
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("def hello") + "def ".length)
        assertNotNull(declaration)
        val usage = file.findElementAt(code.lastIndexOf("hello"))
        assertNotNull(usage)

        val processor = NatsuRenamePsiElementProcessor()
        assertTrue(processor.canProcessElement(declaration!!))
        assertEquals(declaration, processor.substituteElementToRename(usage!!, myFixture.editor))
        val references = processor.findReferences(declaration, GlobalSearchScope.projectScope(project), false)
        assertEquals(1, references.size)
        assertEquals("hello", references.single().element.text)
        assertNotNull(references.single().resolve())

        WriteCommandAction.runWriteCommandAction(project) {
            processor.renameElement(declaration, "greet", emptyArray(), null)
        }

        val updated = myFixture.editor.document.text
        assertTrue(updated.contains("def greet"))
        assertTrue(updated.contains("greet()"))
    }

    fun testRenamesTypeDeclarationAndTypeUses() {
        val code = """
            namespace app

            enum Color {
              case Red
            }

            def identity(value: Color): Color = value
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("enum Color") + "enum ".length)
        assertNotNull(declaration)

        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(declaration!!, "Shade", emptyArray(), null)
        }

        val updated = myFixture.editor.document.text
        assertTrue(updated.contains("enum Shade"))
        assertTrue(updated.contains("value: Shade"))
        assertTrue(updated.contains("): Shade"))
    }

    fun testRenamesLocalBinding() {
        val code = """
            namespace app

            def main(limit: Int): Int = {
              let count = 1
              count + limit
            }
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("let count") + "let ".length)
        assertNotNull(declaration)

        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(declaration!!, "total", emptyArray(), null)
        }

        val updated = myFixture.editor.document.text
        assertTrue(updated.contains("let total = 1"))
        assertTrue(updated.contains("total + limit"))
    }

    fun testRenamesMemberAndMemberUsage() {
        val code = """
            namespace app

            object Math {
              def twice(value: Int): Int = value + value
            }

            def main(): Int = Math.twice(2)
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("def twice") + "def ".length)
        assertNotNull(declaration)

        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(declaration!!, "double", emptyArray(), null)
        }

        val updated = myFixture.editor.document.text
        assertTrue(updated.contains("def double"))
        assertTrue(updated.contains("Math.double(2)"))
    }

    fun testRenamesExtensionAndReceiverCall() {
        val code = """
            namespace app

            def String.exclaim(): String = self + "!"

            def main(): Unit @io = println("hi".exclaim())
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("def String.exclaim") + "def String.".length)
        assertNotNull(declaration)

        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(declaration!!, "shout", emptyArray(), null)
        }

        val updated = myFixture.editor.document.text
        assertTrue(updated.contains("def String.shout"))
        assertTrue(updated.contains("\"hi\".shout()"))
    }

    fun testRenamesInstanceMemberAndUsage() {
        val code = """
            namespace app

            class Box(let value: Int) {
              def get(): Int = value
            }

            def main(): Int = {
              let box = Box(1)
              box.get()
            }
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("def get") + "def ".length)
        assertNotNull(declaration)

        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(declaration!!, "read", emptyArray(), null)
        }

        val updated = myFixture.editor.document.text
        assertTrue(updated.contains("def read"))
        assertTrue(updated.contains("box.read()"))
    }

    fun testRenameReportsExistingNameConflict() {
        val code = """
            namespace app

            def hello(): Unit = ()

            def greet(): Unit = ()
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("def hello") + "def ".length)
        assertNotNull(declaration)
        val processor = NatsuRenamePsiElementProcessor()
        val conflicts = MultiMap<PsiElement, String>()
        processor.findExistingNameConflicts(declaration!!, "greet", conflicts)
        val safe = MultiMap<PsiElement, String>()
        processor.findExistingNameConflicts(declaration, "unique", safe)

        assertTrue(conflicts.get(declaration).isNotEmpty())
        assertTrue(safe.isEmpty())
    }

    fun testRenameReportsInheritedMemberConflict() {
        val code = """
            namespace app

            open class Base(let value: Int) {
              open def greet(): Int = value
            }

            class Child(value: Int) :: Base(value) {
              def hello(): Int = 0
            }
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("def hello") + "def ".length)
        assertNotNull(declaration)
        val conflicts = MultiMap<PsiElement, String>()
        NatsuRenamePsiElementProcessor().findExistingNameConflicts(declaration!!, "greet", conflicts)

        assertTrue(conflicts.get(declaration).isNotEmpty())
    }

    fun testRenamesInfixFunctionAndCalls() {
        val code = """
            namespace app

            infix def combine(left: Int, right: Int): Int = left * 10 + right

            def main(): Unit @io = println("${'$'}{1 combine 2}")
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("def combine") + "def ".length)
        assertNotNull(declaration)

        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(declaration!!, "join", emptyArray(), null)
        }

        val updated = myFixture.editor.document.text
        assertTrue(updated.contains("infix def join"))
        assertTrue(updated.contains("1 join 2"))
    }

    fun testRenamesSymbolicFunctionAndCalls() {
        val code = """
            namespace app

            def ?(): Int = 1

            def main(): Int = ?()
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("def ?") + "def ".length)
        assertNotNull(declaration)

        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(declaration!!, "ask", emptyArray(), null)
        }

        val updated = myFixture.editor.document.text
        assertTrue(updated.contains("def ask"))
        assertTrue(updated.contains("ask()"))
    }

    fun testRenamesSymbolicClassAndTypeUses() {
        val code = """
            namespace app

            class ¥(let value: Int)

            def identity(value: ¥): ¥ = value
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("class ¥") + "class ".length)
        assertNotNull(declaration)

        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(declaration!!, "Shade", emptyArray(), null)
        }

        val updated = myFixture.editor.document.text
        assertTrue(updated.contains("class Shade"))
        assertTrue(updated.contains("value: Shade"))
        assertTrue(updated.contains("): Shade"))
    }

    fun testRenamesMultiTokenSymbolicClass() {
        val code = """
            namespace app

            class **(let value: Int)

            def main(): Int = {
              let box: ** = **(1)
              box.value
            }
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("class **") + "class ".length)
        assertNotNull(declaration)

        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(declaration!!, "Pair", emptyArray(), null)
        }

        val updated = myFixture.editor.document.text
        assertTrue(updated.contains("class Pair"))
        assertTrue(updated.contains("box: Pair = Pair(1)"))
    }

    fun testRenamesSymbolicTypeParameter() {
        val code = """
            namespace app

            def identity[&](value: &): & = value
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("def identity[") + "def identity[".length)
        assertNotNull(declaration)

        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(declaration!!, "T", emptyArray(), null)
        }

        val updated = myFixture.editor.document.text
        assertTrue(updated.contains("def identity[T](value: T): T = value"))
    }

    fun testRenamesSymbolicPatternVariable() {
        val code = """
            namespace app

            def bump(value: Int): Int =
              match (value) {
                case * -> * + 1
              }
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("case *") + "case ".length)
        assertNotNull(declaration)

        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(declaration!!, "n", emptyArray(), null)
        }

        val updated = myFixture.editor.document.text
        assertTrue(updated.contains("case n -> n + 1"))
    }

    fun testRenamesSymbolicEnumCase() {
        val code = """
            namespace app

            enum Choice {
              case *
              case &(value: Int)
            }

            def pick(choice: Choice): Int =
              match (choice) {
                case *() -> 1
                case &(value) -> value
              }
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("case *") + "case ".length)
        assertNotNull(declaration)

        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(declaration!!, "Star", emptyArray(), null)
        }

        val updated = myFixture.editor.document.text
        assertTrue(updated.contains("case Star"))
        assertTrue(updated.contains("case Star()"))
    }

    fun testRenamesSymbolicField() {
        val code = """
            namespace app

            class Box(let &: Int)

            def main(): Int = {
              let box = Box(1)
              box.&
            }
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("let &") + "let ".length)
        assertNotNull(declaration)

        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(declaration!!, "value", emptyArray(), null)
        }

        val updated = myFixture.editor.document.text
        assertTrue(updated.contains("class Box(let value: Int)"))
        assertTrue(updated.contains("box.value"))
    }

    fun testRenamesSymbolicEffectAndOperation() {
        val code = """
            namespace app

            effect & {
              def *(value: Int): Int
            }

            def answer(): Int @& = *(41)

            def main(): Unit @io = {
              let result = handle { answer() } with {
                *(value) -> resume(value + 1)
              }
              println("${'$'}{result}")
            }
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)

        val effect = file.findElementAt(code.indexOf("effect &") + "effect ".length)
        assertNotNull(effect)
        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(effect!!, "tick", emptyArray(), null)
        }
        assertTrue(myFixture.editor.document.text.contains("effect tick"))
        assertTrue(myFixture.editor.document.text.contains("@tick"))

        val operation = file.findElementAt(
            myFixture.editor.document.text.indexOf("def *") + "def ".length,
        )
        assertNotNull(operation)
        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(operation!!, "ask", emptyArray(), null)
        }
        assertTrue(myFixture.editor.document.text.contains("def ask(value: Int): Int"))
        assertTrue(myFixture.editor.document.text.contains("ask(41)"))
        assertTrue(myFixture.editor.document.text.contains("ask(value) ->"))
    }

    fun testRenameIsUndoable() {
        val code = """
            namespace app

            def hello(): Unit = ()

            def main(): Unit = hello()
        """.trimIndent()
        val file = myFixture.configureByText("test.nat", code)
        val declaration = file.findElementAt(code.indexOf("def hello") + "def ".length)
        assertNotNull(declaration)

        WriteCommandAction.runWriteCommandAction(project) {
            NatsuRenamePsiElementProcessor().renameElement(declaration!!, "greet", emptyArray(), null)
        }
        assertTrue(myFixture.editor.document.text.contains("greet()"))

        val editor = FileEditorManager.getInstance(project).selectedEditor
        assertNotNull(editor)
        UndoManager.getInstance(project).undo(editor!!)
        assertTrue(myFixture.editor.document.text.contains("hello()"))
    }
}
