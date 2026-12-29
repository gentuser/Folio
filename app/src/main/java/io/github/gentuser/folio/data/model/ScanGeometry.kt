package io.github.gentuser.folio.data.model

import kotlin.math.max
import kotlin.math.min

/**
 * Geometria condivisa tra la cornice di `CameraScreen` e l'editor di
 * `CropAndEnhanceScreen`: un'unica fonte di verita' per gli inset della
 * guida e per il rettangolo effettivo occupato dall'immagine (Fit o Fill).
 *
 * `CameraScreen` usa `PreviewView` in `FIT_CENTER` con Preview e
 * ImageCapture sullo stesso `ViewPort`: l'intero frame del sensore e'
 * visibile e la foto salvata ha lo stesso rapporto della preview, cosi'
 * la cornice (inset 6%/12% del rettangolo PreviewView) si proietta sulla
 * bitmap ruota EXIF con `fitRect`.
 */
object ScanGeometry {

    /** Inset orizzontale della cornice, frazione della larghezza vista. */
    const val GUIDE_INSET_X_FRACTION = 0.06f

    /** Inset verticale della cornice, frazione dell'altezza vista. */
    const val GUIDE_INSET_Y_FRACTION = 0.12f

    /**
     * Punto del quad di ritaglio (vertici ordinati TL, TR, BR, BL) alla
     * posizione frazionaria ([u], [v]) interpolata bilineare: approssima
     * la mappa pagina -> sorgente per l'anteprima degli overlay, il cui
     * riferimento vero e' la pagina warpata. Per quad quasi rettangolari
     * (il default dritto) coincide con la prospettiva; al salvataggio
     * gli overlay vengono fusi in coordinate pagina esatte.
     */
    fun quadPoint(corners: List<ScanCorner>, u: Float, v: Float): ScanCorner {
        val ordered = ScanCorner.ordered(corners)
        fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)
        return ScanCorner(
            x = lerp(
                lerp(ordered[0].x, ordered[1].x, u),
                lerp(ordered[3].x, ordered[2].x, u),
                v
            ),
            y = lerp(
                lerp(ordered[0].y, ordered[1].y, u),
                lerp(ordered[3].y, ordered[2].y, u),
                v
            )
        )
    }

    /**
     * Rettangolo normalizzato (0f..1f) rispetto a un container: usato per
     * consegnare all'editor la cornice guida esattamente come vista in
     * fotocamera, indipendentemente dalle dimensioni in pixel del preview.
     */
    data class NormalizedRect(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    ) {
        /** Rettangolo in pixel per un container di [width] x [height]. */
        fun toContentRect(width: Float, height: Float): ContentRect = ContentRect(
            left = left * width,
            top = top * height,
            width = (right - left) * width,
            height = (bottom - top) * height,
            scale = 1f
        )

        /** I 4 angoli (TL, TR, BR, BL) in coordinate normalizzate. */
        fun corners(): List<ScanCorner> = listOf(
            ScanCorner(left, top),
            ScanCorner(right, top),
            ScanCorner(right, bottom),
            ScanCorner(left, bottom)
        )
    }

    /** Rettangolo (in pixel del container) occupato dall'immagine scalata. */
    data class ContentRect(
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float,
        val scale: Float
    ) {
        val right: Float get() = left + width
        val bottom: Float get() = top + height
    }

    /** `ContentScale.Fit`: l'intera immagine e' visibile, bande vuote centrate. */
    fun fitRect(
        containerWidth: Float,
        containerHeight: Float,
        imageWidth: Float,
        imageHeight: Float
    ): ContentRect {
        val scale = min(containerWidth / imageWidth, containerHeight / imageHeight)
        val width = imageWidth * scale
        val height = imageHeight * scale
        return ContentRect(
            left = (containerWidth - width) / 2f,
            top = (containerHeight - height) / 2f,
            width = width,
            height = height,
            scale = scale
        )
    }

    /** `PreviewView.ScaleType.FILL_CENTER`: l'immagine copre il container, i bordi in eccesso sono ritagliati. */
    fun fillRect(
        containerWidth: Float,
        containerHeight: Float,
        imageWidth: Float,
        imageHeight: Float
    ): ContentRect {
        val scale = max(containerWidth / imageWidth, containerHeight / imageHeight)
        val width = imageWidth * scale
        val height = imageHeight * scale
        return ContentRect(
            left = (containerWidth - width) / 2f,
            top = (containerHeight - height) / 2f,
            width = width,
            height = height,
            scale = scale
        )
    }

    /**
     * Rettangolo guida per tessere fronte/retro: larghezza 88% del
     * container, altezza da [aspect] (cap al 50% dell'altezza), centrato
     * orizzontalmente e posizionato al 32% dall'alto. Stessa funzione
     * usata dall'overlay in CameraScreen e per i vertici iniziali in
     * editor, cosi' il ritaglio parte esattamente dalla cornice vista.
     */
    fun idGuideRect(containerWidth: Float, containerHeight: Float, aspect: Float): ContentRect {
        var width = containerWidth * 0.88f
        var height = width / aspect
        if (height > containerHeight * 0.5f) {
            height = containerHeight * 0.5f
            width = height * aspect
        }
        return ContentRect(
            left = (containerWidth - width) / 2f,
            top = containerHeight * 0.32f,
            width = width,
            height = height,
            scale = 1f
        )
    }

    /**
     * Rettangolo guida con proporzioni [aspect] (larghezza/altezza):
     * il piu' grande possibile dentro il container, con margine di
     * sicurezza (4% larghezza, 6% altezza) e centrato. [aspect] null =
     * "Libero": margini fissi di [guideRect], senza vincolo di ratio.
     */
    fun guideRectForAspect(
        containerWidth: Float,
        containerHeight: Float,
        aspect: Float?
    ): ContentRect {
        if (aspect == null || aspect <= 0f) return guideRect(containerWidth, containerHeight)
        val maxWidth = containerWidth * 0.92f
        val maxHeight = containerHeight * 0.88f
        val (width, height) = if (maxWidth / aspect > maxHeight) {
            maxHeight * aspect to maxHeight
        } else {
            maxWidth to maxWidth / aspect
        }
        return ContentRect(
            left = (containerWidth - width) / 2f,
            top = (containerHeight - height) / 2f,
            width = width,
            height = height,
            scale = 1f
        )
    }

    /** Rettangolo della cornice di guida, in coordinate del container/preview. */
    fun guideRect(containerWidth: Float, containerHeight: Float): ContentRect =
        ContentRect(
            left = containerWidth * GUIDE_INSET_X_FRACTION,
            top = containerHeight * GUIDE_INSET_Y_FRACTION,
            width = containerWidth * (1f - 2f * GUIDE_INSET_X_FRACTION),
            height = containerHeight * (1f - 2f * GUIDE_INSET_Y_FRACTION),
            scale = 1f
        )

    /**
     * Converte un rettangolo espresso in coordinate del container (es. la
     * cornice) in vertici normalizzati [0,1] rispetto all'immagine, data la
     * posizione/scala con cui l'immagine e' mostrata in quel container.
     * I vertici sono clampati in [0,1]: una guida fuori dal frame visibile
     * non produce mai angoli fuori immagine.
     */
    fun cornersFromContainerRect(
        containerRect: ContentRect,
        imageRect: ContentRect
    ): List<ScanCorner> {
        fun normX(x: Float) = ((x - imageRect.left) / imageRect.width).coerceIn(0f, 1f)
        fun normY(y: Float) = ((y - imageRect.top) / imageRect.height).coerceIn(0f, 1f)
        return listOf(
            ScanCorner(normX(containerRect.left), normY(containerRect.top)),
            ScanCorner(normX(containerRect.right), normY(containerRect.top)),
            ScanCorner(normX(containerRect.right), normY(containerRect.bottom)),
            ScanCorner(normX(containerRect.left), normY(containerRect.bottom))
        )
    }

    /**
     * Riquadro centrato con rapporto pixel [aspect] (larghezza/altezza),
     * massimizzato dentro l'immagine con margine [margin] su ogni lato
     * (coordinate normalizzate [0..1]). Usato quando l'utente sceglie un
     * formato carta fisso: il quad visibile in editor e' esattamente
     * l'area che verra' warpata e salvata nel PDF.
     */
    fun cornersForAspect(
        imageWidth: Int,
        imageHeight: Int,
        aspect: Float,
        margin: Float = 0.02f
    ): List<ScanCorner> {
        if (imageWidth <= 0 || imageHeight <= 0 || aspect <= 0f) return asymmetricInset(0.02f, 0.02f)
        val avail = (1f - 2f * margin).coerceIn(0.1f, 1f)
        val imageAspect = imageWidth.toFloat() / imageHeight.toFloat()
        val (dx, dy) = if (aspect >= imageAspect) {
            avail to (avail * imageAspect / aspect).coerceIn(0.1f, avail)
        } else {
            (avail * aspect / imageAspect).coerceIn(0.1f, avail) to avail
        }
        val left = (1f - dx) / 2f
        val top = (1f - dy) / 2f
        return listOf(
            ScanCorner(left, top),
            ScanCorner(left + dx, top),
            ScanCorner(left + dx, top + dy),
            ScanCorner(left, top + dy)
        )
    }

    /** Rettangolo asimmetrico con inset frazionali sull'immagine stessa. */
    /**
     * Rientra un quadrilatero di [fraction] lungo ciascun lato (es.
     * 0.025 = 2,5% di margine di sicurezza): usato per le tessere
     * fronte/retro cosi' il ritaglio sulla cornice guida non includa
     * mai il tavolo. I vertici sono mosse lungo i vettori dei lati,
     * quindi la forma del quad e' preservata.
     */
    fun insetCorners(corners: List<ScanCorner>, fraction: Float = 0.025f): List<ScanCorner> {
        if (corners.size != 4) return corners
        val f = fraction.coerceIn(0f, 0.2f)
        // Spostamento combinato: f lungo ciascun lato adiacente,
        // a partire dal vertice considerato.
        return listOf(
            ScanCorner(
                corners[0].x + (corners[1].x - corners[0].x) * f +
                    (corners[3].x - corners[0].x) * f,
                corners[0].y + (corners[1].y - corners[0].y) * f +
                    (corners[3].y - corners[0].y) * f
            ),
            ScanCorner(
                corners[1].x + (corners[0].x - corners[1].x) * f +
                    (corners[2].x - corners[1].x) * f,
                corners[1].y + (corners[0].y - corners[1].y) * f +
                    (corners[2].y - corners[1].y) * f
            ),
            ScanCorner(
                corners[2].x + (corners[1].x - corners[2].x) * f +
                    (corners[3].x - corners[2].x) * f,
                corners[2].y + (corners[1].y - corners[2].y) * f +
                    (corners[3].y - corners[2].y) * f
            ),
            ScanCorner(
                corners[3].x + (corners[2].x - corners[3].x) * f +
                    (corners[0].x - corners[3].x) * f,
                corners[3].y + (corners[2].y - corners[3].y) * f +
                    (corners[0].y - corners[3].y) * f
            )
        )
    }

    fun asymmetricInset(insetX: Float, insetY: Float): List<ScanCorner> = listOf(
        ScanCorner(insetX, insetY),
        ScanCorner(1f - insetX, insetY),
        ScanCorner(1f - insetX, 1f - insetY),
        ScanCorner(insetX, 1f - insetY)
    )

    /**
     * Angoli iniziali del ritaglio, allineati alla cornice vista durante
     * lo scatto.
     *
     * Con le dimensioni del preview (`previewWidth`/`previewHeight`, in
     * pixel, rilevate in `CameraScreen`) la cornice viene proiettata
     * attraverso la trasformazione `FIT_CENTER` usata dalla `PreviewView`
     * (stesso `ViewPort` di `ImageCapture`, quindi aspetto identico) e la
     * scala della bitmap catturata, gia' ruota secondo EXIF. Senza preview
     * (import da galleria) si ricade sugli stessi inset frazionali della
     * guida, applicati all'immagine.
     */
    fun initialCropCorners(
        imageWidth: Int,
        imageHeight: Int,
        previewWidth: Float? = null,
        previewHeight: Float? = null,
        /** Cornice ID (fronte/retro) in coordinate preview: prevale sulla guida documento. */
        guideRect: ContentRect? = null,
        /** Ratio della cornice documento scelto in camera (A4/Lettera): null = margini fissi. */
        guideAspect: Float? = null
    ): List<ScanCorner> {
        if (imageWidth <= 0 || imageHeight <= 0) return asymmetricInset(0.02f, 0.02f)
        if (previewWidth != null && previewHeight != null &&
            previewWidth > 0f && previewHeight > 0f
        ) {
            return cornersFromContainerRect(
                containerRect = guideRect ?: guideRectForAspect(
                    previewWidth, previewHeight, guideAspect
                ),
                imageRect = fitRect(
                    containerWidth = previewWidth,
                    containerHeight = previewHeight,
                    imageWidth = imageWidth.toFloat(),
                    imageHeight = imageHeight.toFloat()
                )
            )
        }
        return asymmetricInset(GUIDE_INSET_X_FRACTION, GUIDE_INSET_Y_FRACTION)
    }
}
