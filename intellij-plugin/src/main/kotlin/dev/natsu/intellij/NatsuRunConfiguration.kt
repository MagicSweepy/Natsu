package dev.natsu.intellij

import com.intellij.execution.ExecutionException
import com.intellij.execution.Executor
import com.intellij.execution.configurations.CommandLineState
import com.intellij.execution.configurations.ConfigurationFactory
import com.intellij.execution.configurations.ConfigurationType
import com.intellij.execution.configurations.ConfigurationTypeBase
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.execution.configurations.RunConfigurationBase
import com.intellij.execution.configurations.RunConfigurationOptions
import com.intellij.execution.configurations.RunProfileState
import com.intellij.execution.process.OSProcessHandler
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.process.ProcessHandlerFactory
import com.intellij.execution.process.ProcessTerminatedListener
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.icons.AllIcons
import com.intellij.openapi.components.BaseState
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.SettingsEditor
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.util.ui.FormBuilder
import dev.natsu.compiler.NatsuCompilationException
import dev.natsu.compiler.NatsuCompiler
import dev.natsu.diagnostic.DiagnosticRenderer
import dev.natsu.source.SourceFile
import java.io.File
import java.nio.file.Files
import javax.swing.JComponent
import javax.swing.JPanel

class NatsuRunConfigurationType : ConfigurationTypeBase(
    ID,
    "Natsu",
    "Run a Natsu source file",
    AllIcons.Nodes.Console,
) {
    init {
        addFactory(NatsuConfigurationFactory(this))
    }

    companion object {
        const val ID = "NatsuRunConfiguration"
    }
}

class NatsuConfigurationFactory(type: ConfigurationType) : ConfigurationFactory(type) {
    override fun getId(): String = NatsuRunConfigurationType.ID

    override fun createTemplateConfiguration(project: Project): RunConfiguration =
        NatsuRunConfiguration(project, this, "Natsu")

    override fun getOptionsClass(): Class<out BaseState> = NatsuRunConfigurationOptions::class.java
}

class NatsuRunConfigurationOptions : RunConfigurationOptions() {
    private var myScriptPath by string("")

    fun getScriptPath(): String = myScriptPath ?: ""

    fun setScriptPath(value: String) {
        myScriptPath = value
    }
}

class NatsuRunConfiguration(project: Project,
                            factory: ConfigurationFactory,
                            name: String) : RunConfigurationBase<NatsuRunConfigurationOptions>(project, factory, name) {
    override fun getOptions(): NatsuRunConfigurationOptions =
        super.getOptions() as NatsuRunConfigurationOptions

    var scriptPath: String
        get() = getOptions().getScriptPath()
        set(value) {
            getOptions().setScriptPath(value)
        }

    override fun getConfigurationEditor(): SettingsEditor<out RunConfiguration> = NatsuSettingsEditor()

    override fun getState(executor: Executor, environment: ExecutionEnvironment): RunProfileState =
        object : CommandLineState(environment) {
            override fun startProcess(): ProcessHandler {
                val script = File(getOptions().getScriptPath())
                if (!script.isFile) {
                    throw ExecutionException("Natsu source file not found: ${script.path}")
                }
                val jar = Files.createTempFile("natsu-run-", ".jar").toFile()
                try {
                    val source = SourceFile(script.absolutePath, script.readText())
                    NatsuCompiler.forDirectory(script.absoluteFile.parentFile ?: File("."))
                        .buildJar(source, jar)
                } catch (error: NatsuCompilationException) {
                    throw ExecutionException(render(error))
                } catch (error: Exception) {
                    throw ExecutionException("Natsu compilation failed: ${error.message ?: error.javaClass.simpleName}")
                }
                val java = javaExecutable()
                val command = GeneralCommandLine(java.absolutePath, "-jar", jar.absolutePath)
                    .withWorkDirectory(script.absoluteFile.parentFile)
                OSProcessHandler.deleteFileOnTermination(command, jar)
                val process = ProcessHandlerFactory.getInstance().createColoredProcessHandler(command)
                ProcessTerminatedListener.attach(process)
                return process
            }
        }

    private fun render(error: NatsuCompilationException): String =
        error.diagnostics.joinToString("\n") { group ->
            group.diagnostics.joinToString("\n") { diagnostic ->
                DiagnosticRenderer.render(group.source, diagnostic)
            }
        }.ifEmpty { "Natsu compilation failed" }

    private fun javaExecutable(): File {
        val home = File(System.getProperty("java.home"))
        return listOf(File(home, "bin/java.exe"), File(home, "bin/java")).first { it.isFile }
    }
}

private class NatsuSettingsEditor : SettingsEditor<NatsuRunConfiguration>() {
    private val pathField = TextFieldWithBrowseButton()
    private val panel: JPanel

    init {
        pathField.addBrowseFolderListener(
            null,
            FileChooserDescriptorFactory.createSingleFileDescriptor("nat")
                .withTitle("Select Natsu Source File"),
        )
        panel = FormBuilder.createFormBuilder()
            .addLabeledComponent("Natsu source file", pathField)
            .getPanel()
    }

    override fun resetEditorFrom(configuration: NatsuRunConfiguration) {
        pathField.text = configuration.scriptPath
    }

    override fun applyEditorTo(configuration: NatsuRunConfiguration) {
        configuration.scriptPath = pathField.text
    }

    override fun createEditor(): JComponent = panel
}
