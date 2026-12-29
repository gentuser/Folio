package io.github.gentuser.folio.domain

import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Trasforma uno scatto/import di firma in PNG con sfondo trasparente
 * (`signature.png` in `filesDir`): alfa morbido con feathering attorno
 * alla soglia (sfondo chiaro -> alpha 0, tratto scuro/blu -> alpha
 * pieno con bordi antialiasati), rimozione di micro-puntini isolati e
 * smoothing dell'alfa (blur 3x3 + unsharp, che conserva i bordi del
 * tratto), poi auto-trim dello spazio vuoto attorno al tratto.
 * I pixel risultano non-distruttivi: il colore originale del tratto
 * e' conservato, cambia solo l'alfa. Il filtro scelto in editor
 * (Originale/B-N/Grigio) determina se il tratto resta colorato o
 * viene uniformato prima di qui.
 */
object SignatureProcessor {

    /** Rettangolo di trim (inclusive) in pixel. */
    data class TrimRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left + 1
        val height: Int get() = bottom - top + 1
    }

    /** Soglia di luminosita' di default (0..255): sopra, con feather, trasparente. */
    const val DEFAULT_THRESHOLD = 185

    /** Nitidezza/smoothing di default (0..100): forza dell'unsharp sull'alfa. */
    const val DEFAULT_SHARPNESS = 75

    /** Mezza fascia di feathering attorno alla soglia (pixel in 0..255). */
    /** Mezza banda di feathering di default (pixel in 0..255). */
    const val DEFAULT_FEATHER = 20

    /** Luminanza (0..255) di un pixel ARGB, con operazioni bit pure (JVM-testabile). */
    fun luminanceOf(p: Int): Int =
        (299 * ((p shr 16) and 0xFF) + 587 * ((p shr 8) and 0xFF) + 114 * (p and 0xFF)) / 1000

    /**
     * Alfa per luminosita' con feathering: pixel sopra
     * `threshold + [FEATHER]` -> 0, sotto `threshold - [FEATHER]` ->
     * 255, transizione lineare nella fascia intermedia (anti-aliasing
     * morbido, niente bordi seghettati). Pura e testabile su JVM.
     */
    fun alphaForLuminance(
        luminance: Int,
        threshold: Int = DEFAULT_THRESHOLD,
        feather: Int = DEFAULT_FEATHER
    ): Int {
        val t = threshold.coerceIn(0, 255)
        val f = feather.coerceIn(0, 255)
        val transparentAbove = (t + f).coerceAtMost(255)
        val opaqueBelow = (t - f).coerceAtLeast(0)
        return when {
            luminance >= transparentAbove -> 0
            luminance <= opaqueBelow -> 255
            else -> ((transparentAbove - luminance).toFloat() /
                (transparentAbove - opaqueBelow).toFloat() * 255f).toInt().coerceIn(0, 255)
        }
    }

    /**
     * Alfa da quanto un pixel e' piu' SCURO dello sfondo locale
     * ([drop] = luminosita' sfondo - luminosita' pixel): drop <=
     * `center - feather` -> 0 (carta/ombre), drop >= `center + feather`
     * -> 255 (tratto), transizione lineare in mezzo. Pura.
     */
    fun alphaForDrop(drop: Int, center: Int, feather: Int): Int {
        val c = center.coerceIn(0, 255)
        val f = feather.coerceIn(0, 255)
        val opaqueAbove = (c + f).coerceAtMost(255)
        val transparentBelow = (c - f).coerceAtLeast(0)
        return when {
            drop >= opaqueAbove -> 255
            drop <= transparentBelow -> 0
            else -> ((drop - transparentBelow).toFloat() /
                (opaqueAbove - transparentBelow).toFloat() * 255f).toInt().coerceIn(0, 255)
        }
    }

    /**
     * Stima dello sfondo locale: due passate di box blur separabile
     * (orizzontale + verticale) sulle luminanze. Lo sfondo viene
     * stimato a scala grossa, quindi i tratti sottili non lo
     * influenzano: la carta resta carta anche in ombra, mentre il
     * tratto resta nettamente piu' scuro del proprio intorno.
     * Pura e testabile su JVM.
     */
    fun backgroundLuminance(luminances: IntArray, width: Int, height: Int): IntArray {
        if (width <= 0 || height <= 0 || luminances.size < width * height) return IntArray(0)
        val radius = (width / 48).coerceIn(6, 80)
            .coerceAtMost((min(width, height) / 2).coerceAtLeast(1))
        var current = luminances.copyOf()
        repeat(2) { current = boxBlurSeparable(current, width, height, radius) }
        return current
    }

    /**
     * Box blur separabile (orizzontale poi verticale) via somme
     * prefisse: finestra [x-r, x+r] clippata ai bordi (media sul
     * numero reale di campioni nella finestra).
     */
    private fun boxBlurSeparable(src: IntArray, width: Int, height: Int, radius: Int): IntArray {
        val r = radius.coerceIn(1, max(1, min(width, height) / 2))
        val tmp = IntArray(src.size)
        val prefix = IntArray(width + 1)
        for (y in 0 until height) {
            var acc = 0
            for (x in 0 until width) {
                acc += src[y * width + x]
                prefix[x + 1] = acc
            }
            for (x in 0 until width) {
                val lo = max(0, x - r)
                val hi = min(width - 1, x + r)
                tmp[y * width + x] = (prefix[hi + 1] - prefix[lo]) / (hi - lo + 1)
            }
        }
        val out = IntArray(src.size)
        val colPrefix = IntArray(height + 1)
        for (x in 0 until width) {
            var acc = 0
            for (y in 0 until height) {
                acc += tmp[y * width + x]
                colPrefix[y + 1] = acc
            }
            for (y in 0 until height) {
                val lo = max(0, y - r)
                val hi = min(height - 1, y + r)
                out[y * width + x] = (colPrefix[hi + 1] - colPrefix[lo]) / (hi - lo + 1)
            }
        }
        return out
    }

    /**
     * Alfa RELATIVO allo sfondo locale per ogni pixel di [pixels]
     * (ARGB). A differenza di [computeAlphas] (soglia assoluta di
     * luminosita'), confronta ogni pixel con lo sfondo stimato nel
     * suo intorno: carta in ombra e sfondi colorati restano
     * trasparenti anche in Originale/Grigio, dove la soglia globale
     * li rendeva opachi. [threshold] sposta il centro della banda
     * (piu' alta = piu' tratto conservato), [sharpness] ne allarga
     * la fascia di feathering. Pura e testabile su JVM.
     */
    fun computeAlphasAdaptive(
        pixels: IntArray,
        width: Int,
        height: Int,
        threshold: Int = DEFAULT_THRESHOLD,
        sharpness: Int = DEFAULT_SHARPNESS
    ): IntArray {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return IntArray(0)
        val luminances = IntArray(pixels.size) { luminanceOf(pixels[it]) }
        val background = backgroundLuminance(luminances, width, height)
        // Centro della banda in termini di "caduta" rispetto allo sfondo:
        // default 185 -> 56 livelli sotto lo sfondo locale.
        val center = ((255 - threshold.coerceIn(0, 255)) * 0.8f).toInt().coerceIn(24, 120)
        val feather = (4f + sharpness.coerceIn(0, 100) * 0.36f).toInt()
        val alphas = IntArray(pixels.size)
        for (i in pixels.indices) {
            alphas[i] = alphaForDrop(background[i] - luminances[i], center, feather)
        }
        return smoothAlpha(removeIsolatedPixels(alphas, width, height), width, height)
    }

    /**
     * Alfa per ogni pixel di [pixels] (ARGB): feathering sulla
     * luminosita', rimozione di puntini isolati e smoothing morbido
     * dell'alfa. Pura e testabile su JVM.
     */
    fun computeAlphas(
        pixels: IntArray,
        width: Int,
        height: Int,
        threshold: Int = DEFAULT_THRESHOLD,
        sharpness: Int = DEFAULT_SHARPNESS
    ): IntArray {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return IntArray(0)
        // Lo slider Smoothing controlla la larghezza della banda di
        // feathering: 0 -> +-4 (taglio quasi netto), 75 -> +-31,
        // 100 -> +-40 (transizione molto morbida).
        val feather = (4f + sharpness.coerceIn(0, 100) * 0.36f).toInt()
        val alphas = IntArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            alphas[i] = alphaForLuminance(luminanceOf(p), threshold, feather)
        }
        return smoothAlpha(removeIsolatedPixels(alphas, width, height), width, height)
    }

    /**
     * Copia di [bitmap] con l'alfa applicato da [computeAlphas]: anteprima
     * live in tempo reale (la bitmap di ingresso non viene modificata ne'
     * riciclata, resta referenziata da Compose).
     */
    fun applyTransparency(
        bitmap: Bitmap,
        threshold: Int = DEFAULT_THRESHOLD,
        sharpness: Int = DEFAULT_SHARPNESS
    ): Bitmap {
        // ARGB_8888 OBBLIGATORIO (mai ereditare una eventuale config
        // RGB_565 dell'input: perderebbe il canale alpha).
        val copy = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val pixels = IntArray(copy.width * copy.height)
        copy.getPixels(pixels, 0, copy.width, 0, 0, copy.width, copy.height)
        // Alfa relativo allo sfondo locale per TUTTI i filtri: con la
        // soglia assoluta, carta/ombre in Originale e Grigio restavano
        // opachi (solo B/N, con sfondo bianco puro, funzionava).
        val alphas = computeAlphasAdaptive(pixels, copy.width, copy.height, threshold, sharpness)
        for (i in pixels.indices) {
            // RGB invariato dal filtro (Originale/Grigio/B-N), solo
            // l'alfa viene calcolato SEMPRE dallo sfondo locale. Dove
            // l'alfa e' 0, RGB=0: con RGB>0 su pixel trasparenti il
            // disegno Canvas/Compose li rendeva opachi bianchi invece
            // di lasciare trasparire la scacchiera (in B/N funzionava
            // perche' lo sfondo era gia' nero).
            pixels[i] = if (alphas[i] == 0) 0 else
                (alphas[i] shl 24) or (pixels[i] and 0x00FFFFFF)
        }
        copy.setPixels(pixels, 0, copy.width, 0, 0, copy.width, copy.height)
        return copy
    }

    /**
     * Rimuove i pixel opachi senza alcun vicino (8 connessioni) con
     * alfa >= 128: polvere/carta isolata, non tratti (anche diagonali
     * hanno vicini). Pura.
     */
    fun removeIsolatedPixels(alphas: IntArray, width: Int, height: Int): IntArray {
        if (width <= 0 || height <= 0 || alphas.size < width * height) return alphas
        val out = alphas.copyOf()
        for (y in 0 until height) {
            for (x in 0 until width) {
                val idx = y * width + x
                if (alphas[idx] < 200) continue
                var neighbors = 0
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        val ny = y + dy
                        if (nx in 0 until width && ny in 0 until height &&
                            alphas[ny * width + nx] >= 128
                        ) neighbors++
                    }
                }
                if (neighbors == 0) out[idx] = 0
            }
        }
        return out
    }

    /**
     * Blur 3x3 sull'alfa seguito da unsharp (rinforzo di contrasto
     * locale): i bordi restano nitidi e lo sfondo non sviluppa alone
     * semi-trasparente, mentre le micro-irregolarita' vengono ammorbidite.
     * Pura.
     */
    fun smoothAlpha(
        alphas: IntArray,
        width: Int,
        height: Int,
        strength: Float = 1.2f
    ): IntArray {
        if (width <= 0 || height <= 0 || alphas.size < width * height) return alphas
        val out = IntArray(alphas.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var sum = 0
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        sum += alphas[(y + dy).coerceIn(0, height - 1) * width +
                            (x + dx).coerceIn(0, width - 1)]
                    }
                }
                val blurred = sum / 9
                val original = alphas[y * width + x]
                // Blur + rinforzo locale: strength 0 -> solo blur (soft),
                // strength 1 -> originale, >1 -> bordi nitidi.
                out[y * width + x] = (blurred + strength * (original - blurred)).toInt().coerceIn(0, 255)
            }
        }
        return out
    }

    /**
     * Bounding box dei pixel con alfa > [threshold], con [padding] di
     * sicurezza; null se non c'e' alcun tratto visibile. Pura.
     */
    fun trimBounds(
        alphas: IntArray,
        width: Int,
        height: Int,
        threshold: Int = 16,
        padding: Int = 4
    ): TrimRect? {
        if (width <= 0 || height <= 0 || alphas.size < width * height) return null
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                if (alphas[row + x] > threshold) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) return null
        return TrimRect(
            left = max(0, minX - padding),
            top = max(0, minY - padding),
            right = min(width - 1, maxX + padding),
            bottom = min(height - 1, maxY + padding)
        )
    }

    /**
     * Decodifica [source] (EXIF-aware), lo ridimensiona a lato lungo
     * <= 1600 px, applica alfa+trim e scrive il PNG in [dest].
     * Ritorna false se la sorgente e' illeggibile o senza tratto.
     */
    fun process(
        source: File,
        dest: File,
        threshold: Int = DEFAULT_THRESHOLD,
        sharpness: Int = DEFAULT_SHARPNESS
    ): Boolean {
        val decoded = ImageProcessor.decodeSampledBitmapFromFile(
            source, ImageProcessor.FULL_RES_MAX_DIMENSION
        ) ?: return false
        return processBitmap(decoded, dest, threshold, sharpness)
    }

    /**
     * Come [process] ma parte da una bitmap gia' ritagliata/filtrata
     * (es. dalla schermata di edit firma): ridimensiona a lato lungo
     * <= 1600 px, applica alfa+trim e scrive il PNG in [dest].
     * L'input non viene riciclato: lavora su una copia. Ritorna false
     * se non c'e' alcun tratto visibile.
     */
    fun processBitmap(
        input: Bitmap,
        dest: File,
        threshold: Int = DEFAULT_THRESHOLD,
        sharpness: Int = DEFAULT_SHARPNESS
    ): Boolean {
        // Copia difensiva in ARGB_8888 (un eventuale RGB_565 perderebbe
        // l'alfa): downscaleBitmap ricicla l'input quando scala, ma la
        // bitmap del chiamante deve restare intatta.
        var bitmap = ImageProcessor.downscaleBitmap(
            input.copy(Bitmap.Config.ARGB_8888, true), MAX_DIMENSION
        )
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val alphas = computeAlphasAdaptive(pixels, bitmap.width, bitmap.height, threshold, sharpness)
        for (i in pixels.indices) {
            // Come in applyTransparency: RGB=0 dove alfa=0.
            pixels[i] = if (alphas[i] == 0) 0 else
                (alphas[i] shl 24) or (pixels[i] and 0x00FFFFFF)
        }
        bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val trim = trimBounds(alphas, bitmap.width, bitmap.height) ?: run {
            bitmap.recycle()
            return false
        }
        val trimmed = Bitmap.createBitmap(bitmap, trim.left, trim.top, trim.width, trim.height)
        if (trimmed !== bitmap) bitmap.recycle()
        val ok = runCatching {
            dest.parentFile?.mkdirs()
            FileOutputStream(dest).use { out ->
                trimmed.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }.isSuccess
        // Se il trim ha creato una copia, `bitmap` e' gia' stato riciclato
        // sopra; in ogni caso la bitmap finale non serve piu'.
        trimmed.recycle()
        return ok
    }

    private const val MAX_DIMENSION = 1600
}
