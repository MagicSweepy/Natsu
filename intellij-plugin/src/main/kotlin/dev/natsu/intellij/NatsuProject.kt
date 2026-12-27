package dev.natsu.intellij

import dev.natsu.ide.IdeUsage
import dev.natsu.ide.NatsuIdeService
import dev.natsu.ide.NatsuProjectIndex
import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal object NatsuProject {
    private val indexes = ConcurrentHashMap<String, NatsuProjectIndex>()

    fun usages(service: NatsuIdeService, target: NatsuTargetResolver.Target): List<IdeUsage> {
        val local = service.usages(target.loaded, target.definition)
        val basePath = target.file.project.basePath ?: return local
        val index = indexes.computeIfAbsent(basePath) { NatsuProjectIndex(File(it)) }
        val project = index.usages(target.definition)
        return (local + project).distinctBy { it.file to it.span }
    }
}
