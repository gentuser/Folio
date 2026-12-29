package io.github.gentuser.folio.data.model

/**
 * Trasformazione di un overlay (firma o testo) sulla pagina warpata
 * finale, in coordinate normalizzate 0..1: [centerX]/[centerY] sono il
 * centro rispetto alla pagina, [scale] e' la larghezza della firma
 * come frazione della larghezza pagina (per il testo: dimensione del
 * carattere come frazione dell'altezza pagina), [rotationDegrees] la
 * rotazione attorno al centro. La UI li mostra come overlay
 * modificabili finche' la pagina non viene salvata: al salvataggio
 * vengono fusi (flatten) nella bitmap finale.
 */
data class OverlayTransform(
    val centerX: Float = 0.5f,
    val centerY: Float = 0.85f,
    val scale: Float = 0.35f,
    val rotationDegrees: Float = 0f
) {
    fun movedBy(dx: Float, dy: Float): OverlayTransform =
        copy(
            centerX = (centerX + dx).coerceIn(0f, 1f),
            centerY = (centerY + dy).coerceIn(0f, 1f)
        )

    fun scaledBy(factor: Float, minScale: Float, maxScale: Float): OverlayTransform =
        copy(scale = (scale * factor).coerceIn(minScale, maxScale))

    fun rotatedBy(degrees: Float): OverlayTransform =
        copy(rotationDegrees = ((rotationDegrees + degrees) % 360f + 360f) % 360f)
}

/** Overlay firma: la bitmap PNG trasparente vive in `filesDir/signature.png`. */
data class SignatureOverlay(val transform: OverlayTransform)

/** Overlay testo singolo (es. data/luogo): un solo blocco per pagina. */
data class TextOverlay(
    val text: String,
    /** Colore ARGB (es. nero o blu scuro). */
    val color: Int,
    val transform: OverlayTransform
)

/**
 * Overlay non ancora fusi di UNA pagina del viewer: firma e/o testo
 * posizionati dall'utente, con flag di modifica attiva. Vengono
 * disegnati (flatten) sulla bitmap salvata solo al click su "Finito".
 *
 * Le coordinate sono NORMALIZZATE 0f..1f rispetto alla sola immagine
 * della pagina (centro + larghezza come frazione della larghezza
 * pagina): il Box a schermo le traduce in px con
 * offsetX = centerX*W - width/2, widthPx = scale*W, e il flatten usa
 * le stesse frazioni sulla bitmap reale, cosi' posizione e dimensioni
 * coincidono esattamente tra anteprima e salvataggio.
 */
data class PageOverlaysState(
    val signature: SignatureOverlay? = null,
    val signatureEditing: Boolean = false,
    val text: TextOverlay? = null,
    val textEditing: Boolean = false
) {
    val hasContent: Boolean get() = signature != null || text != null
}
