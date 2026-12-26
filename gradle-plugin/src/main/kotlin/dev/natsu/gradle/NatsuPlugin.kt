package dev.natsu.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.BasePlugin

class NatsuPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        project.plugins.apply(BasePlugin::class.java)
        val extension = project.extensions.create("natsu", NatsuExtension::class.java, project.objects)
        val sourceDirectory = extension.sourceDirectory.convention(
            project.layout.projectDirectory.dir("src/main/natsu"),
        )
        val compile = project.tasks.register("compileNatsu", NatsuCompileTask::class.java) { task ->
            task.group = "build"
            task.description = "Compiles Natsu sources under src/main/natsu"
            task.sourceDirectory.set(sourceDirectory)
            task.mainFile.set(extension.mainFile)
            task.classesDirectory.set(project.layout.buildDirectory.dir("classes/natsu/main"))
            task.entryFile.set(project.layout.buildDirectory.file("natsu/main.txt"))
        }
        val jar = project.tasks.register("natsuJar", NatsuJarTask::class.java) { task ->
            task.group = "build"
            task.description = "Builds an executable Natsu jar"
            task.classesDirectory.set(compile.flatMap { it.classesDirectory })
            task.entryFile.set(compile.flatMap { it.entryFile })
            task.archiveFile.set(
                project.layout.buildDirectory.file("libs/${project.name}-${project.version}.jar"),
            )
        }
        project.tasks.named(BasePlugin.ASSEMBLE_TASK_NAME).configure { task ->
            task.dependsOn(jar)
        }
    }
}
