package io.github.gentuser.folio.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.IdDocumentType
import io.github.gentuser.folio.data.model.ScanGeometry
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

    /**
     * Rettangolo guida ID (fronte/retro) in coordinate della PreviewView,
     * registrato da CameraScreen: permette all'editor di partire con i
     * vertici esattamente sulla cornice tessera vista durante lo scatto.
     */
    private val _lastIdGuideRect = MutableStateFlow<ScanGeometry.ContentRect?>(null)
    val lastIdGuideRect: StateFlow<ScanGeometry.ContentRect?> = _lastIdGuideRect.asStateFlow()

    fun setLastIdGuideRect(rect: ScanGeometry.ContentRect?) {
        _lastIdGuideRect.value = rect
    }

    /**
     * Ratio della cornice guida documento (A4 Vert./Orizz., Lettera)
     * scelto in CameraScreen; null = Libero/margini fissi o modalita'
     * fronte/retro (che usa [lastIdGuideRect]). L'editor riproietta la
     * cornice con lo stesso ratio, cosi' i vertici iniziali coincidono.
     */
    private val _lastGuideAspect = MutableStateFlow<Float?>(null)
    val lastGuideAspect: StateFlow<Float?> = _lastGuideAspect.asStateFlow()

    fun setLastGuideAspect(aspect: Float?) {
        _lastGuideAspect.value = aspect
    }

    /**
     * True quando la sorgente appena catturata e' il foglio A4 gia'
     * composto da [io.github.gentuser.folio.domain.DocumentComposer]:
     * l'editor deve aprire con formato A4 Vert. e ritaglio a tutto
     * foglio (0f..1f), senza toccare le maniglie. Consumato (azzerato)
     * da CropEnhanceViewModel al caricamento.
     */
    private val _lastComposedA4 = MutableStateFlow(false)
    val lastComposedA4: StateFlow<Boolean> = _lastComposedA4.asStateFlow()

    fun setLastComposedA4(value: Boolean) {
        _lastComposedA4.value = value
    }

    /**
     * Cornice guida firma (3:1) vista in CameraScreen, in frazioni del
     * preview: l'editor in modalita' firma parte con i vertici esattamente
     * su questa cornice. Consumata (azzerata) da CropEnhanceViewModel.
     */
    private val _lastSignatureGuideRect = MutableStateFlow<ScanGeometry.NormalizedRect?>(null)
    val lastSignatureGuideRect: StateFlow<ScanGeometry.NormalizedRect?> =
        _lastSignatureGuideRect.asStateFlow()

    fun setLastSignatureGuideRect(rect: ScanGeometry.NormalizedRect?) {
        _lastSignatureGuideRect.value = rect
    }

    /**
     * True dopo un salvataggio firma completato in editor: SettingsScreen
     * lo raccoglie per mostrare la conferma e si azzera subito dopo.
     */
    private val _signatureSaved = MutableStateFlow(false)
    val signatureSaved: StateFlow<Boolean> = _signatureSaved.asStateFlow()

    fun setSignatureSaved(value: Boolean) {
        _signatureSaved.value = value
    }

    fun addPage(page: ScannedPage) {
        _pendingPages.update { it + page }
    }

    fun clearPendingPages() {
        _pendingPages.value = emptyList()
    }

    // --- Modalita' "Carte di identita'" (fronte -> retro su A4) ---

    /** Tipo di tessera scelto (null = modalita' documento normale). */
    private val _idCardType = MutableStateFlow<IdDocumentType?>(null)
    val idCardType: StateFlow<IdDocumentType?> = _idCardType.asStateFlow()

    /**
     * Slot foto grezze (file catturati, non ancora processati) della
     * modalita' fronte/retro: restano in CameraScreen finche' l'utente
     * preme "Genera immagine finale". Null = slot vuoto.
     */
    private val _idCardFrontFile = MutableStateFlow<java.io.File?>(null)
    val idCardFrontFile: StateFlow<java.io.File?> = _idCardFrontFile.asStateFlow()

    private val _idCardBackFile = MutableStateFlow<java.io.File?>(null)
    val idCardBackFile: StateFlow<java.io.File?> = _idCardBackFile.asStateFlow()

    fun setIdCardType(type: IdDocumentType?) {
        _idCardType.value = type
        if (type == null) clearIdCardSlots()
    }

    fun setIdCardFrontFile(file: java.io.File?) {
        _idCardFrontFile.value = file
    }

    fun setIdCardBackFile(file: java.io.File?) {
        _idCardBackFile.value = file
    }

    fun clearIdCardSlots() {
        _idCardFrontFile.value = null
        _idCardBackFile.value = null
    }

    fun clearIdCard() {
        _idCardType.value = null
        clearIdCardSlots()
    }

    companion object {
        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ScanSessionViewModel() as T
        }
    }
}
