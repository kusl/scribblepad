package com.github.kusl.scribblepad

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class PadViewModel(private val store: PageStore, private val settings: Settings) : ViewModel() {
    /** The page. Snapshot state rather than a StateFlow, so adding a point redraws without recomposing. */
    val strokes = mutableStateListOf<List<Offset>>()

    val location: StateFlow<Boolean?> = settings.location

    private var restored = false

    init {
        viewModelScope.launch {
            // Strokes drawn while the file was loading stay on top of the restored page.
            strokes.addAll(0, store.load())
            restored = true
        }
    }

    fun undo() {
        strokes.removeLastOrNull()
    }

    fun clear() = strokes.clear()

    fun setLocation(on: Boolean) = settings.setLocation(on)

    /** Called from onStop; never overwrites the stored page before it has been read back. */
    fun persist() {
        if (restored) store.save(strokes.map { it.toList() })
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) as ScribblePadApp
                PadViewModel(app.pageStore, app.settings)
            }
        }
    }
}
