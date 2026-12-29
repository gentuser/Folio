package io.github.gentuser.folio.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** Tiene i file catturati nella sessione corrente (Batch Mode) e i toggle di cattura. */
class CameraViewModel : ViewModel() {

    private val _batchFiles = MutableStateFlow<List<File>>(emptyList())
    val batchFiles: StateFlow<List<File>> = _batchFiles.asStateFlow()

    private val _isFlashOn = MutableStateFlow(false)
    val isFlashOn: StateFlow<Boolean> = _isFlashOn.asStateFlow()

    private val _autoCaptureEnabled = MutableStateFlow(false)
    val autoCaptureEnabled: StateFlow<Boolean> = _autoCaptureEnabled.asStateFlow()

    fun addCapture(file: File) {
        _batchFiles.value = _batchFiles.value + file
    }

    fun clearBatch() {
        _batchFiles.value = emptyList()
    }

    fun toggleFlash() {
        _isFlashOn.value = !_isFlashOn.value
    }

    fun setAutoCapture(enabled: Boolean) {
        _autoCaptureEnabled.value = enabled
    }

    companion object {
        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                CameraViewModel() as T
        }
    }
}
