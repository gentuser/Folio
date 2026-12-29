package io.github.gentuser.folio.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFilter
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.model.ScanCorner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/**
 * Pagina scansionata accumulata in memoria durante una sessione multi-pagina.
 *
 * L'immagine processata (ritaglio prospettico + filtro) e' salvata su disco
 * (cache/filesDir, vedi [io.github.gentuser.folio.data.repository.DocumentRepository.newSessionPageFile])
 * e qui viene tenuto solo il percorso: nessuna Bitmap pesante resta in RAM.
 * [originalPath] e' il percorso della foto sorgente, conservato per poter
 * importare la pagina anche nell'archivio Room al salvataggio finale.
 */
data class ScannedPage(
    val id: String = UUID.randomUUID().toString(),
    /** Percorso del file JPEG processato salvato in filesDir/scans/session. */
    val processedPath: String,
    /** Percorso della foto sorgente (se ancora disponibile). */
    val originalPath: String? = null,
    val format: PageFormat,
    val orientation: DocumentOrientation,
    val filter: PageFilter,
    val widthPx: Int,
    val heightPx: Int,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val exposure: Float = 0f,
    val corners: List<ScanCorner> = emptyList()
)

/**
 * Stato di sessione condiviso tra [CameraScreen] e [CropAndEnhanceScreen].
 *
 * Va istanziato con scope sulla NavGraph (es. `viewModel(viewModelStoreOwner =
 * navController)` in FolioNavHost): sopravvive al popBackStack da Crop a
 * Camera e viene svuotato solo dopo un salvataggio PDF riuscito.
 */
class ScanSessionViewModel : ViewModel() {

    private val _pendingPages = MutableStateFlow<List<ScannedPage>>(emptyList())
    val pendingPages: StateFlow<List<ScannedPage>> = _pendingPages.asStateFlow()

    /**
     * Dimensione (pixel) dell'ultima `PreviewView` vista in CameraScreen
     * (larghezza x altezza). Permette a `CropEnhanceViewModel` di proiettare
     * esattamente la cornice di guida (FIT_CENTER, stesso ViewPort di
     * ImageCapture) sui vertici normalizzati
     * della bitmap catturata, cosi' il ritaglio iniziale coincide con
     * l'area che l'utente vedeva mentre scattava.
     */
    private val _lastPreviewSize = MutableStateFlow<Pair<Int, Int>?>(null)
    val lastPreviewSize: StateFlow<Pair<Int, Int>?> = _lastPreviewSize.asStateFlow()

    fun setLastPreviewSize(size: Pair<Int, Int>) {
        if (size.first > 0 && size.second > 0) _lastPreviewSize.value = size
    }

    fun addPage(page: ScannedPage) {
        _pendingPages.update { it + page }
    }

    fun clearPendingPages() {
        _pendingPages.value = emptyList()
    }

    companion object {
        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ScanSessionViewModel() as T
        }
    }
}
