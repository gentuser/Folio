package io.github.gentuser.folio.domain

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import io.github.gentuser.folio.data.model.SignatureOverlay
import io.github.gentuser.folio.data.model.TextOverlay

/**
 * Fusione definitiva (flatten) di firma e testo sulla bitmap finale
 * della pagina: disegna la firma trasparente e il testo con le
 * coordinate/scala/rotazione esatte, poi il risultato viene
 * compresso in JPEG/PDF. La bitmap passata e' una copia creata dalla
 * pipeline (warp/filtro/regolazioni), quindi viene disegnata in
 * place e restituita.
 */
object OverlayRenderer {

    fun flatten(
        page: Bitmap,
        signature: Bitmap?,
        signatureOverlay: SignatureOverlay?,
        text: TextOverlay?
    ): Bitmap {
        if (signature == null && text == null) return page
        // BitmapFactory.decodeFile restituisce bitmap IMMUTABILI: Canvas
        // su di esse lancia IllegalStateException. Copia mutabile
        // difensiva (la sorgente non viene riciclata qui: e' del
        // chiamante), cosi' il disegno e' sempre sicuro.
        val mutablePage = if (page.isMutable) page else
            page.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(mutablePage)
        if (signature != null && signatureOverlay != null) {
            val t = signatureOverlay.transform
            val widthPx = t.scale * page.width
            val heightPx = widthPx * signature.height / signature.width
            // ATTENZIONE all'ordine: in Android post* PRE-moltiplica
            // (M = op * M), quindi per ottenere
            // M = T(centro) * R * S * T(-meta' sorgente) le operazioni
            // vanno applicate in ordine inverso. L'ordine opposto
            // spostava la firma verso l'alto-sinistra in proporzione
            // alla distanza del centro dall'origine.
            val matrix = Matrix().apply {
                setTranslate(0f, 0f)
                postTranslate(-signature.width / 2f, -signature.height / 2f)
                postScale(
                    widthPx / signature.width,
                    heightPx / signature.height
                )
                postRotate(t.rotationDegrees)
                postTranslate(page.width * t.centerX, page.height * t.centerY)
            }
            canvas.drawBitmap(signature, matrix, null)
        }
        if (text != null) {
            val t = text.transform
            val paint = Paint().apply {
                color = text.color
                textSize = t.scale * page.height
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
                isAntiAlias = true
            }
            canvas.save()
            canvas.translate(page.width * t.centerX, page.height * t.centerY)
            canvas.rotate(t.rotationDegrees)
            // Baseline a circa meta' carattere sotto il centro.
            canvas.drawText(text.text, 0f, paint.textSize * 0.35f, paint)
            canvas.restore()
        }
        return mutablePage
    }
}
