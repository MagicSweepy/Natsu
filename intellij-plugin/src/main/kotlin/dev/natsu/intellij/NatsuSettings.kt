package dev.natsu.intellij

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage

@State(name = "NatsuSettings", storages = [Storage("natsu.xml")])
class NatsuSettings : PersistentStateComponent<NatsuSettings.State> {
    class State {
        var executable: String = ""
    }

    private var state = State()

    override fun getState(): State = state

    override fun loadState(state: State) {
        this.state = state
    }

    fun resolvedExecutable(): String {
        val configured = state.executable.trim()
        if (configured.isNotEmpty()) return configured
        val environment = System.getenv("NATSU_EXECUTABLE")?.trim().orEmpty()
        return environment.ifEmpty { "natsu" }
    }

    companion object {
        fun getInstance(): NatsuSettings =
            ApplicationManager.getApplication().getService(NatsuSettings::class.java)
    }
}
