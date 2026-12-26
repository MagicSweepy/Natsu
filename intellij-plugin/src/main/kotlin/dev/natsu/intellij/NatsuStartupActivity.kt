package dev.natsu.intellij

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.lang.Language
import com.intellij.lang.LanguageAnnotators
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileTypes.FileTypeEvent
import com.intellij.openapi.fileTypes.FileTypeListener
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.fileTypes.LanguageFileType
import com.intellij.openapi.fileTypes.PlainTextLanguage
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.StartupActivity
import java.util.Collections

// TODO: Check out TextMate bundle?
class NatsuStartupActivity : StartupActivity {
    override fun runActivity(project: Project) {
        NatsuAnnotatorRegistrar.register()
        val connection = ApplicationManager.getApplication().messageBus.connect(project)
        connection.subscribe(FileTypeManager.TOPIC, object : FileTypeListener {
            override fun beforeFileTypesChanged(event: FileTypeEvent) = Unit

            override fun fileTypesChanged(event: FileTypeEvent) {
                NatsuAnnotatorRegistrar.register()
                DaemonCodeAnalyzer.getInstance(project).restart()
            }
        })
    }
}

internal object NatsuAnnotatorRegistrar {
    private val registered: MutableSet<Language> = Collections.synchronizedSet(HashSet())

    fun register() {
        val manager = FileTypeManager.getInstance()
        val types = listOfNotNull(
            manager.getFileTypeByFileName("example.nat"),
            manager.getFileTypeByExtension("nat"),
        )
        types.mapNotNull { (it as? LanguageFileType)?.language }
            .filter { it !== PlainTextLanguage.INSTANCE }
            .forEach { language ->
                if (registered.add(language)) {
                    LanguageAnnotators.INSTANCE.addExplicitExtension(language, NatsuAnnotator())
                }
            }
    }
}
