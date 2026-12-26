package dev.natsu.intellij

import com.intellij.openapi.options.Configurable
import java.awt.BorderLayout
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JTextField

class NatsuSettingsConfigurable : Configurable {
    private var executableField: JTextField? = null

    private val settings: NatsuSettings
        get() = NatsuSettings.getInstance()

    override fun getDisplayName(): String = "Natsu"

    override fun createComponent(): JComponent {
        val panel = JPanel(BorderLayout(8, 0))
        panel.border = BorderFactory.createEmptyBorder(8, 8, 8, 8)
        val field = JTextField(settings.state.executable, 40)
        executableField = field
        panel.add(JLabel("Natsu executable:"), BorderLayout.WEST)
        panel.add(field, BorderLayout.CENTER)
        return panel
    }

    override fun isModified(): Boolean = executableField?.text?.trim().orEmpty() != settings.state.executable

    override fun apply() {
        settings.state.executable = executableField?.text?.trim().orEmpty()
    }

    override fun reset() {
        executableField?.text = settings.state.executable
    }

    override fun disposeUIResources() {
        executableField = null
    }
}
