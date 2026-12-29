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

    /** Rettangolo asimmetrico con inset frazionali sull'immagine stessa. */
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
        previewHeight: Float? = null
    ): List<ScanCorner> {
        if (imageWidth <= 0 || imageHeight <= 0) return asymmetricInset(0.02f, 0.02f)
        if (previewWidth != null && previewHeight != null &&
            previewWidth > 0f && previewHeight > 0f
        ) {
            return cornersFromContainerRect(
                containerRect = guideRect(previewWidth, previewHeight),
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
