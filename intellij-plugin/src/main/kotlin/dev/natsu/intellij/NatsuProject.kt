package dev.natsu.intellij

import dev.natsu.ide.IdeUsage
import dev.natsu.ide.NatsuIdeService
import java.io.File

internal object NatsuProject {
    fun usages(service: NatsuIdeService, target: NatsuTargetResolver.Target): List<IdeUsage> {
        val local = service.usages(target.loaded, target.definition)
        val basePath = target.file.project.basePath ?: return local
        val project = service.usagesInProject(File(basePath), target.definition)
        return (local + project).distinctBy { it.file to it.span }
    }
}
