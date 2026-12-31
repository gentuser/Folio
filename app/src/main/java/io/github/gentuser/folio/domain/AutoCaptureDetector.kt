package io.github.gentuser.folio.domain

import io.github.gentuser.folio.data.model.ScanCorner
import kotlin.math.max
import kotlin.math.min

/**
 * Decisione di auto-scatto: scatta solo se il foglio e' stato rilevato
 * in OGNI frame analizzato per almeno [Config.minStableMillis], con
 * angoli quasi immobili, copertura adeguata e nitidezza sufficiente.
 * Funzione pura (stato esplicito, nessun Android): testabile su JVM e
 * riusata dalla `ImageAnalysis` in `CameraScreen`.
 *
 * Il rilevamento del quadrilatero e la stima di nitidezza vengono dal
 * chiamante (ImageProcessor.detectDocumentCorners + gradiente medio);
 * qui vive solo la logica temporale che distingue un foglio fermo da
 * uno in movimento, da un'ombra o da un fotogramma sfocato.
 */
class AutoCaptureDetector(private val config: Config = Config.DEFAULT) {

    data class Config(
        /** Durata minima di stabilita' prima dello scatto. */
        val minStableMillis: Long = 700L,
        /** Spostamento massimo (normalizzato 0..1) di un angolo tra frame. */
        val maxCornerDrift: Float = 0.012f,
        /** Area minima del quad rispetto al frame. */
        val minAreaFraction: Double = 0.40,
        /** Nitidezza minima (gradiente medio, scala 0..255). */
        val minSharpness: Double = 8.0,
        /** Pausa dopo uno scatto: un nuovo foglio deve ri-stabilizzarsi. */
        val cooldownMillis: Long = 3_000L
    ) {
        companion object {
            val DEFAULT = Config()
        }
    }

    enum class Status { IDLE, DETECTING, STABLE, TRIGGERED }

    data class FrameObservation(
        /** Angoli del foglio rilevati (null = nessun quad valido). */
        val corners: List<ScanCorner>?,
        /** Gradiente medio del frame (nitidezza). */
        val sharpness: Double,
        /** Area del quad / area del frame, 0f..1f. */
        val areaFraction: Double = corners?.let { quadArea(it) } ?: 0.0,
        /** Istante della misura, `SystemClock.elapsedRealtime()`. */
        val timestampMillis: Long
    )

    data class Decision(
        val shouldCapture: Boolean,
        val status: Status,
        /** Progresso 0f..1f della stabilita' richiesta (UI: anello di attesa). */
        val stabilityProgress: Float
    )

    private var stableSinceMillis: Long? = null
    private var lastCorners: List<ScanCorner>? = null
    private var lastTriggerMillis: Long = Long.MIN_VALUE / 2

    /** Valuta un frame: `shouldCapture=true` una sola volta per stabilita'. */
    fun onFrame(frame: FrameObservation): Decision {
        val now = frame.timestampMillis
        if (now - lastTriggerMillis < config.cooldownMillis) {
            stableSinceMillis = null
            lastCorners = frame.corners
            return Decision(false, Status.IDLE, 0f)
        }
        val corners = frame.corners
        val sharpEnough = frame.sharpness >= config.minSharpness
        val areaOk = frame.areaFraction >= config.minAreaFraction
        if (corners == null || corners.size != 4 || !sharpEnough || !areaOk) {
            stableSinceMillis = null
            lastCorners = corners
            return Decision(false, Status.IDLE, 0f)
        }
        val previous = lastCorners
        val driftOk = previous == null || previous.size == 4 &&
            previous.zip(corners).all { (a, b) ->
                max(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y)) <= config.maxCornerDrift
            }
        if (!driftOk) {
            stableSinceMillis = now
            lastCorners = corners
            return Decision(false, Status.DETECTING, 0f)
        }
        val since = stableSinceMillis ?: now.also { stableSinceMillis = it }
        val progress = ((now - since).toFloat() / config.minStableMillis.toFloat())
            .coerceIn(0f, 1f)
        lastCorners = corners
        return if (progress >= 1f) {
            stableSinceMillis = null
            lastTriggerMillis = now
            Decision(true, Status.TRIGGERED, 1f)
        } else {
            Decision(false, Status.STABLE, progress)
        }
    }

    /** Riarmare subito (es. foglio rimosso / modalita' cambiata). */
    fun reset() {
        stableSinceMillis = null
        lastCorners = null
    }

    companion object {
        /** Area del poligono (shoelace) in frazione dell'unita' di coordinate. */
        fun quadArea(corners: List<ScanCorner>): Double {
            if (corners.size < 3) return 0.0
            var sum = 0.0
            for (i in corners.indices) {
                val a = corners[i]
                val b = corners[(i + 1) % corners.size]
                sum += a.x.toDouble() * b.y.toDouble() - b.x.toDouble() * a.y.toDouble()
            }
            return kotlin.math.abs(sum) / 2.0
        }
    }
}
