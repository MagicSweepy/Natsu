package dev.natsu.intellij

import com.intellij.execution.ExecutionException
import com.intellij.execution.Executor
import com.intellij.execution.configurations.CommandLineState
import com.intellij.execution.configurations.ConfigurationFactory
import com.intellij.execution.configuration.EnvironmentVariablesComponent
import com.intellij.execution.configurations.ConfigurationType
import com.intellij.execution.configurations.ConfigurationTypeBase
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.execution.configurations.RunConfigurationBase
import com.intellij.execution.configurations.RunConfigurationOptions
import com.intellij.execution.configurations.RunProfileState
import com.intellij.execution.process.ProcessAdapter
import com.intellij.execution.process.ProcessEvent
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
import com.intellij.ui.RawCommandLineEditor
import com.intellij.util.ui.FormBuilder
import dev.natsu.compiler.NatsuCompilationException
import dev.natsu.diagnostic.DiagnosticRenderer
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
    private var myWorkingDirectory by string("")
    private var myProgramArguments by string("")
    private var myEnvironmentVariables by map<String, String>()

    fun getScriptPath(): String = myScriptPath ?: ""

    fun setScriptPath(value: String) {
        myScriptPath = value
    }

    fun getWorkingDirectory(): String = myWorkingDirectory ?: ""

    fun setWorkingDirectory(value: String) {
        myWorkingDirectory = value
    }

    fun getProgramArguments(): String = myProgramArguments ?: ""

    fun setProgramArguments(value: String) {
        myProgramArguments = value
    }

    fun getEnvironmentVariables(): Map<String, String> = myEnvironmentVariables

    fun setEnvironmentVariables(value: Map<String, String>) {
        myEnvironmentVariables = HashMap(value)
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

    var workingDirectory: String
        get() = getOptions().getWorkingDirectory()
        set(value) {
            getOptions().setWorkingDirectory(value)
        }

    var programArguments: String
        get() = getOptions().getProgramArguments()
        set(value) {
            getOptions().setProgramArguments(value)
        }

    var environmentVariables: Map<String, String>
        get() = getOptions().getEnvironmentVariables()
        set(value) {
            getOptions().setEnvironmentVariables(value)
        }

    override fun getConfigurationEditor(): SettingsEditor<out RunConfiguration> = NatsuSettingsEditor()

    override fun getState(executor: Executor, environment: ExecutionEnvironment): RunProfileState =
        object : CommandLineState(environment) {
            override fun startProcess(): ProcessHandler {
                val options = getOptions()
                val script = File(options.getScriptPath())
                if (!script.isFile) {
                    throw ExecutionException("Natsu source file not found: ${script.path}")
                }
                val workingDirectory = NatsuRun.workingDirectory(script, options.getWorkingDirectory())
                if (!workingDirectory.isDirectory) {
                    throw ExecutionException("Natsu working directory not found: ${workingDirectory.path}")
                }
                val jar = Files.createTempFile("natsu-run-", ".jar").toFile()
                try {
                    NatsuRun.buildJar(script, jar)
                } catch (error: NatsuCompilationException) {
                    throw ExecutionException(render(error))
                } catch (error: Exception) {
                    throw ExecutionException("Natsu compilation failed: ${error.message ?: error.javaClass.simpleName}")
                }
                val command = NatsuRun.command(
                    script,
                    jar,
                    workingDirectory.path,
                    options.getProgramArguments(),
                    options.getEnvironmentVariables(),
                )
                val process = ProcessHandlerFactory.getInstance().createColoredProcessHandler(command)
                process.addProcessListener(object : ProcessAdapter() {
                    override fun processTerminated(event: ProcessEvent) {
                        jar.delete()
                    }
                })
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
}

private class NatsuSettingsEditor : SettingsEditor<NatsuRunConfiguration>() {
    private val pathField = TextFieldWithBrowseButton()
    private val workingDirectoryField = TextFieldWithBrowseButton()
    private val argumentsField = RawCommandLineEditor()
    private val environment = EnvironmentVariablesComponent()
    private val panel: JPanel

    init {
        pathField.addBrowseFolderListener(
            null,
            FileChooserDescriptorFactory.createSingleFileDescriptor("nat")
                .withTitle("Select Natsu Source File"),
        )
        workingDirectoryField.addBrowseFolderListener(
            null,
            FileChooserDescriptorFactory.createSingleFolderDescriptor()
                .withTitle("Select Working Directory"),
        )
        panel = FormBuilder.createFormBuilder()
            .addLabeledComponent("Natsu source file", pathField)
            .addLabeledComponent("Working directory", workingDirectoryField)
            .addLabeledComponent("Program arguments", argumentsField)
            .addComponent(environment)
            .getPanel()
    }

    override fun resetEditorFrom(configuration: NatsuRunConfiguration) {
        pathField.text = configuration.scriptPath
        workingDirectoryField.text = configuration.workingDirectory
        argumentsField.text = configuration.programArguments
        environment.setEnvs(configuration.environmentVariables)
    }

    override fun applyEditorTo(configuration: NatsuRunConfiguration) {
        configuration.scriptPath = pathField.text
        configuration.workingDirectory = workingDirectoryField.text
        configuration.programArguments = argumentsField.text
        configuration.environmentVariables = environment.envs
    }

    override fun createEditor(): JComponent = panel
}
