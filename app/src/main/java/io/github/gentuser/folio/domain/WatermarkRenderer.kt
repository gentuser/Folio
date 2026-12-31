package io.github.gentuser.folio.domain

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import kotlin.math.min

/**
 * Filigrana rapida: scritta diagonale semitrasparente. Viene esposta
 * anche in anteprima nell'editor di ritaglio (su copia) e fusa
 * definitivamente nella bitmap finale al salvataggio. Disegnata su
 * una copia mutabile; la bitmap sorgente non viene alterata.
 */
object WatermarkRenderer {

    // Il testo predefinito e' localizzato in strings.xml
    // (`watermark_default`): i chiamanti lo risolvono con
    // stringResource / Context.getString e lo passano ad [apply].

    fun apply(bitmap: Bitmap, text: String, angleDegrees: Float = -30f): Bitmap {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return bitmap
        val copy = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        if (copy === bitmap) return copy
        val canvas = Canvas(copy)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(70, 128, 128, 128)
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        // Altezza carattere ~ 1/9 della dimensione minore, ripetizione
        // verticale per coprire pagine alte.
        val fontSize = (min(copy.width, copy.height) / 9f).coerceAtLeast(16f)
        paint.textSize = fontSize
        val step = fontSize * 2.6f
        canvas.save()
        canvas.translate(copy.width / 2f, copy.height / 2f)
        canvas.rotate(angleDegrees)
        var y = -copy.height / 2f + step / 2f
        while (y < copy.height / 2f) {
            canvas.drawText(trimmed, 0f, y, paint)
            y += step
        }
        canvas.restore()
        return copy
    }
}
