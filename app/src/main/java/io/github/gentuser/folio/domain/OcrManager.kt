package io.github.gentuser.folio.domain

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.googlecode.tesseract.android.ResultIterator
import com.googlecode.tesseract.android.TessBaseAPI
import io.github.gentuser.folio.FolioApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * OCR on-device con Tesseract (wrapper FOSS `tesseract4android`,
 * nessuna Google Play Services / Firebase / ML Kit). Ogni errore
 * (modelli `tessdata` assenti, inizializzazione fallita, immagine
 * illeggibile) viene trasformato in un risultato vuoto con log,
 * mai in un'eccezione verso la UI o verso l'export PDF.
 *
 * Firme pubbliche invariate rispetto alla versione ML Kit:
 * [recognizeBitmap] / [recognizeFile] restituiscono sempre
 * [OcrResult] (`lines` + `plainText`), quindi `OcrIndexer`,
 * `PdfExporter` e `CropEnhanceViewModel` non cambiano.
 *
 * I modelli `*.traineddata` (formato `tessdata_fast`, Apache-2.0) per
 * le 6 lingue supportate sono inclusi in `assets/tessdata/` ed
 * estratti automaticamente in `filesDir/tessdata/` al primo uso;
 * possono essere sostituiti copiando file direttamente in
 * `filesDir/tessdata/`. Senza modelli il risultato e' vuoto e non
 * crasha. Lingua: preferenza `language` in Impostazioni, altrimenti
 * locale di sistema; fallback a `eng` se il modello della lingua
 * richiesta manca localmente.
 */
object OcrManager {

    private const val TAG = "OcrManager"
    private const val TESSDATA_DIR = "tessdata"
    private const val FALLBACK_LANGUAGE = "eng"
    /** Lato lungo massimo dato a Tesseract: evita OOM / blocchi su CPU. */
    private const val MAX_OCR_DIMENSION = 2000

    @Volatile
    private var appContext: Context? = null

    // TessBaseAPI non e' thread-safe: un'unica istanza condivisa,
    // serializzata da questo mutex, riciclata solo quando la lingua
    // cambia o l'inizializzazione fallisce.
    private val mutex = Mutex()
    private var tessApi: TessBaseAPI? = null
    private var initializedLanguage: String? = null

    /** Da chiamare da `Application.onCreate()`: fornisce il contesto
     *  per `filesDir/tessdata` e per la preferenza di lingua. */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /**
     * True se in `filesDir/tessdata/` è presente almeno un modello
     * `*.traineddata` (estrazione da `assets/tessdata/` inclusa).
     * Senza modelli l'OCR restituisce sempre vuoto: i chiamanti che
     * indicizzano documenti devono controllare prima di marcare il
     * documento come indicizzato, altrimenti il documento resterebbe
     * marcato `ocrIndexed` con testo vuoto anche dopo l'arrivo dei
     * modelli (bug osservato on-device: documento con `ocrIndexed=1`
     * e `ocrText` vuoto).
     */
    fun hasModels(): Boolean {
        val context = appContext ?: return false
        val tessdataDir = File(context.filesDir, TESSDATA_DIR)
        extractTessdataFromAssets(context, tessdataDir)
        return availableModels(tessdataDir).isNotEmpty()
    }

    /** Codici lingua dei modelli `*.traineddata` presenti in [tessdataDir]. */
    private fun availableModels(tessdataDir: File): Set<String> =
        tessdataDir.listFiles { file ->
            file.isFile && file.name.endsWith(".traineddata")
        }?.map { it.name.removeSuffix(".traineddata") }?.toSet().orEmpty()

    /**
     * Riconosce il testo nella [bitmap] (gia' orientata EXIF dal
     * chiamante). Le coordinate delle righe sono normalizzate alla
     * dimensione della bitmap passata. La bitmap del chiamante non
     * viene mai riciclata.
     */
    suspend fun recognizeBitmap(bitmap: Bitmap): OcrResult = withContext(Dispatchers.Default) {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return@withContext OcrResult(emptyList())
        }
        // Copia ridimensionata (la sorgente resta intatta): Tesseract
        // lavora sulla copia, i box vengono normalizzati su di essa.
        val scaled = downscaleCopy(bitmap, MAX_OCR_DIMENSION)
        val source = scaled ?: bitmap
        try {
            mutex.withLock {
                runCatching { recognizeLocked(source) }.getOrDefault(OcrResult(emptyList()))
            }
        } finally {
            scaled?.recycle()
        }
    }

    /**
     * Decodifica il file (EXIF-aware, lato lungo entro [maxDimension])
     * e vi applica l'OCR. Usato per la copia negli appunti e per
     * l'indicizzazione per ricerca; l'export PDF invece riconosce
     * sulla bitmap gia' compressa in JPEG, per allineare il livello
     * di testo esattamente all'immagine incorporata.
     */
    suspend fun recognizeFile(file: File, maxDimension: Int = 2000): OcrResult =
        withContext(Dispatchers.IO) {
            val bitmap = ImageProcessor.decodeSampledBitmapFromFile(file, maxDimension)
                ?: return@withContext OcrResult(emptyList())
            try {
                recognizeBitmap(bitmap)
            } finally {
                bitmap.recycle()
            }
        }

    private fun recognizeLocked(bitmap: Bitmap): OcrResult {
        val context = appContext ?: run {
            Log.w(TAG, "OcrManager.init(context) non chiamata: OCR disabilitato, risultato vuoto")
            return OcrResult(emptyList())
        }
        val tessdataDir = File(context.filesDir, TESSDATA_DIR)
        extractTessdataFromAssets(context, tessdataDir)
        val available = availableModels(tessdataDir)
        if (available.isEmpty()) {
            Log.w(
                TAG,
                "Nessun modello *.traineddata in ${tessdataDir.absolutePath}: " +
                    "OCR disabilitato, risultato vuoto"
            )
            return OcrResult(emptyList())
        }
        val requested = preferredLanguageCode(context)
        val language = resolveLanguage(available, requested)
        if (language != requested) {
            Log.i(TAG, "Modello '$requested' assente: fallback a '$language'")
        }
        val api = ensureInitialized(context, language) ?: return OcrResult(emptyList())
        // Chiamate native non guardate prima d'ora: un errore qui
        // (es. UnsatisfiedLinkError se libtesseract non carica)
        // diventava eccezione verso la UI, contro il contratto
        // dichiarato in testa a questa classe.
        return runCatching {
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            api.setImage(bitmap)
            extractLines(api, bitmap.width, bitmap.height)
        }.getOrDefault(OcrResult(emptyList()))
    }

    /** Istanza pronta per [language], oppure null (con log) se
     *  l'inizializzazione fallisce. Va chiamata sotto [mutex]. */
    private fun ensureInitialized(context: Context, language: String): TessBaseAPI? {
        val current = tessApi
        if (current != null && initializedLanguage == language) return current
        runCatching { current?.recycle() }
        val api = runCatching { TessBaseAPI() }.getOrNull() ?: run {
            Log.e(TAG, "Impossibile creare TessBaseAPI")
            tessApi = null
            initializedLanguage = null
            return null
        }
        val ok = runCatching {
            api.init(context.filesDir.absolutePath, language)
        }.getOrDefault(false)
        if (!ok) {
            Log.e(TAG, "Tesseract init fallita per lingua '$language'")
            runCatching { api.recycle() }
            tessApi = null
            initializedLanguage = null
            return null
        }
        tessApi = api
        initializedLanguage = language
        return api
    }

    /** Estrae da `assets/tessdata/` in `filesDir/tessdata/` i modelli
     *  non ancora presenti. Best effort: ogni fallimento e' solo un log. */
    private fun extractTessdataFromAssets(context: Context, tessdataDir: File) {
        runCatching {
            val names = context.assets.list(TESSDATA_DIR) ?: return
            if (names.isEmpty()) return
            tessdataDir.mkdirs()
            for (name in names) {
                if (!name.endsWith(".traineddata")) continue
                val target = File(tessdataDir, name)
                if (target.isFile && target.length() > 0) continue
                context.assets.open("$TESSDATA_DIR/$name").use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
            }
        }.onFailure {
            Log.w(TAG, "Estrazione tessdata da assets fallita: ${it.message}")
        }
    }

    /** Lingua preferita: preferenza Impostazioni (tag BCP 47, "" =
     *  sistema), altrimenti locale di sistema, mappata a codice Tesseract. */
    private fun preferredLanguageCode(context: Context): String {
        val tag = context.getSharedPreferences(
            FolioApplication.PREFS_NAME, Context.MODE_PRIVATE
        ).getString(FolioApplication.PREF_LANGUAGE, "") ?: ""
        return tessdataCodeForTag(
            if (tag.isNotBlank()) tag else Locale.getDefault().toLanguageTag()
        )
    }

    /** Tag BCP 47 / codice Tesseract -> codice `tessdata` (ita, eng, ...). */
    internal fun tessdataCodeForTag(tag: String?): String {
        val primary = tag?.lowercase(Locale.ROOT)
            ?.substringBefore('-')?.substringBefore('_').orEmpty()
        return when (primary) {
            "it", "ita" -> "ita"
            "en", "eng" -> "eng"
            "fr", "fra" -> "fra"
            "es", "spa" -> "spa"
            "pt", "por" -> "por"
            "de", "deu" -> "deu"
            else -> FALLBACK_LANGUAGE
        }
    }

    /** Lingua da usare: la richiesta se il modello e' presente,
     *  altrimenti `eng`, altrimenti qualsiasi modello disponibile. */
    internal fun resolveLanguage(available: Set<String>, requested: String): String {
        if (requested in available) return requested
        if (FALLBACK_LANGUAGE in available) return FALLBACK_LANGUAGE
        return available.sorted().firstOrNull() ?: requested
    }

    /** Copia ridimensionata senza riciclare la sorgente; null se
     *  la bitmap e' gia' entro [maxDimension]. */
    private fun downscaleCopy(bitmap: Bitmap, maxDimension: Int): Bitmap? {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxDimension) return null
        val scale = maxDimension.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }

    /** Righe a livello RIL_TEXTLINE con box normalizzati (0f..1f). */
    private fun extractLines(api: TessBaseAPI, width: Int, height: Int): OcrResult {
        // getUTF8Text() forza il riconoscimento: in tesseract4android
        // getResultIterator() senza riconoscimento preliminare
        // restituisce null (verificato on-device).
        val fullText = runCatching { api.getUTF8Text() }.getOrNull().orEmpty()
        val lines = mutableListOf<OcrLine>()
        val iterator: ResultIterator? = runCatching { api.getResultIterator() }.getOrNull()
        if (iterator != null) {
            try {
                val level = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE
                iterator.begin()
                while (iterator.next(level)) {
                    val text = runCatching { iterator.getUTF8Text(level) }
                        .getOrNull()?.trim().orEmpty()
                    if (text.isEmpty()) continue
                    val box = runCatching { iterator.getBoundingBox(level) }.getOrNull()
                    lines += if (box != null && box.size >= 4) {
                        OcrLine(
                            text = text,
                            left = (box[0].toFloat() / width).coerceIn(0f, 1f),
                            top = (box[1].toFloat() / height).coerceIn(0f, 1f),
                            // getBoundingBox restituisce [x1, y1, x2, y2].
                            right = (box[2].toFloat() / width).coerceIn(0f, 1f),
                            bottom = (box[3].toFloat() / height).coerceIn(0f, 1f)
                        )
                    } else {
                        OcrLine(text, 0f, 0f, 1f, 0.1f)
                    }
                }
            } finally {
                runCatching { iterator.delete() }
                runCatching { api.clear() }
            }
        } else {
            runCatching { api.clear() }
        }
        // L'iteratore puo' saltare righe presenti nel testo completo
        // (rilevato on-device: prima riga assente da iteratore WORD e
        // TEXTLINE, presente in getUTF8Text()): le righe non coperte
        // vengono recuperate con box di fallback, cosi' plainText
        // resta sempre completo per ricerca/copia.
        val covered = lines.map { normalizeOcrText(it.text) }.toSet()
        for (raw in fullText.lines()) {
            val text = raw.trim()
            if (text.isNotEmpty() && normalizeOcrText(text) !in covered) {
                lines += OcrLine(text, 0f, 0f, 1f, 0.1f)
            }
        }
        return OcrResult(lines.sanitizedOcrLines())
    }

    private fun normalizeOcrText(text: String): String =
        text.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
}
