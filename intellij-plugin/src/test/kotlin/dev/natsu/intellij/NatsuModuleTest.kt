package dev.natsu.intellij

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.io.File
import java.nio.file.Files

class NatsuModuleTest : BasePlatformTestCase() {
    fun testSiblingModuleFilesResolveAndNavigate() {
        val directory = Files.createTempDirectory("natsu-ide-module").toFile()
        try {
            val moduleDirectory = File(directory, "sample").apply { mkdirs() }
            File(moduleDirectory, "First.nat").writeText("namespace sample\n\ntrait First { def first(): Unit }\n")
            File(moduleDirectory, "Second.nat").writeText("namespace sample\n\ntrait Second { def second(): Unit }\n")
            val useFile = File(moduleDirectory, "Use.nat")
            useFile.writeText("namespace sample\n\ndef use(value: Second): Unit = ()\n")
            val use = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(useFile)!!
            myFixture.openFileInEditor(use)
            val file = myFixture.file
            val offset = file.text.indexOf("Second")

            val diagnostics = NatsuCheck.diagnostics(file)
            assertTrue(diagnostics.toString(), diagnostics.isEmpty())
            val targets = NatsuGotoDeclarationHandler().getGotoDeclarationTargets(
                file.findElementAt(offset),
                offset,
                myFixture.editor,
            )

            assertNotNull(targets)
            assertTrue(targets!!.isNotEmpty())
            assertEquals("Second.nat", targets[0].containingFile.name)
        } finally {
            directory.deleteRecursively()
        }
    }

    fun testUnsavedSiblingChangesInvalidateDiagnostics() {
        val directory = Files.createTempDirectory("natsu-ide-cache").toFile()
        try {
            val moduleDirectory = File(directory, "sample").apply { mkdirs() }
            val firstFile = File(moduleDirectory, "First.nat")
            firstFile.writeText("namespace sample\n\ntrait First { def first(): Unit }\n")
            val useFile = File(moduleDirectory, "Use.nat")
            useFile.writeText("namespace sample\n\ndef use(value: First): Unit = ()\n")
            val use = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(useFile)!!
            myFixture.openFileInEditor(use)
            val file = myFixture.file

            assertTrue(NatsuCheck.diagnostics(file).toString(), NatsuCheck.diagnostics(file).isEmpty())
            assertTrue(NatsuCheck.diagnostics(file).toString(), NatsuCheck.diagnostics(file).isEmpty())

            val first = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(firstFile)!!
            val document = FileDocumentManager.getInstance().getDocument(first)!!
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText("namespace sample\n")
            }

            val diagnostics = NatsuCheck.diagnostics(file)
            assertTrue(diagnostics.toString(), diagnostics.any { it.message.contains("First") })
        } finally {
            directory.deleteRecursively()
        }
    }

    fun testBundledStdlibSourceFilesCheckTogether() {
        val placeholder = myFixture.configureByText("placeholder.nat", "namespace app\n")
        val monad = NatsuPsiFiles.resolve(placeholder, "stdlib/natsu/Monad.nat")
        assertNotNull(monad)
        myFixture.openFileInEditor(monad!!.virtualFile)
        val file = myFixture.file
        val offset = file.text.indexOf("Applicative")

        assertTrue(NatsuCheck.diagnostics(file).toString(), NatsuCheck.diagnostics(file).isEmpty())
        val targets = NatsuGotoDeclarationHandler().getGotoDeclarationTargets(
            file.findElementAt(offset),
            offset,
            myFixture.editor,
        )

        assertNotNull(targets)
        assertTrue(targets!!.any { it.containingFile.name == "Applicative.nat" })
    }
}
