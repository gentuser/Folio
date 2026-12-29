package io.github.gentuser.folio

import io.github.gentuser.folio.domain.SignatureProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignatureProcessorTest {

    @Test
    fun `alpha is transparent for light background and opaque for dark stroke`() {
        // Default 185 con feather +-20: >= 205 trasparente, <= 165 opaco.
        assertEquals(0, SignatureProcessor.alphaForLuminance(255))
        assertEquals(0, SignatureProcessor.alphaForLuminance(205))
        assertEquals(255, SignatureProcessor.alphaForLuminance(165))
        assertEquals(255, SignatureProcessor.alphaForLuminance(120))
        assertEquals(255, SignatureProcessor.alphaForLuminance(0))
        val mid = SignatureProcessor.alphaForLuminance(185)
        assertTrue("mid alpha should be between 0 and 255, was $mid", mid in 1..254)
    }

    @Test
    fun `threshold moves the feather band`() {
        // Threshold 150: banda 130..170.
        assertEquals(255, SignatureProcessor.alphaForLuminance(130, 150))
        assertEquals(0, SignatureProcessor.alphaForLuminance(170, 150))
        assertTrue(SignatureProcessor.alphaForLuminance(150, 150) in 1..254)
        // Il tratto scuro resta opaco a qualsiasi soglia.
        assertEquals(255, SignatureProcessor.alphaForLuminance(0, 0))
        assertEquals(255, SignatureProcessor.alphaForLuminance(0, 255))
        // Soglia oltre i limiti viene clampata.
        assertEquals(SignatureProcessor.alphaForLuminance(200, 255), SignatureProcessor.alphaForLuminance(200, 500))
        assertEquals(SignatureProcessor.alphaForLuminance(200, 0), SignatureProcessor.alphaForLuminance(200, -10))
    }

    @Test
    fun `isolated dust pixels are removed but diagonal strokes survive`() {
        val alphas = IntArray(5 * 5)
        alphas[2 * 5 + 2] = 255 // puntino isolato
        val cleaned = SignatureProcessor.removeIsolatedPixels(alphas, 5, 5)
        assertEquals(0, cleaned[2 * 5 + 2])

        val diagonal = IntArray(5 * 5)
        diagonal[0 * 5 + 0] = 255
        diagonal[1 * 5 + 1] = 255
        diagonal[2 * 5 + 2] = 255
        val kept = SignatureProcessor.removeIsolatedPixels(diagonal, 5, 5)
        assertEquals(255, kept[2 * 5 + 2])
    }

    @Test
    fun `smoothing controls the feather band width`() {
        // Feather stretto (+-4): 200 e' gia' sopra la soglia trasparente.
        assertEquals(0, SignatureProcessor.alphaForLuminance(200, 185, feather = 4))
        assertEquals(255, SignatureProcessor.alphaForLuminance(170, 185, feather = 4))
        // Feather largo (+-40): 170 e 200 sono entrambi in transizione.
        assertTrue(SignatureProcessor.alphaForLuminance(170, 185, feather = 40) in 1..254)
        assertTrue(SignatureProcessor.alphaForLuminance(200, 185, feather = 40) in 1..254)
    }

    fun `sharpness widening the band softens mid gray but keeps thin strokes sharp`() {
        // Immagine uniforme grigio 200: smoothing 0 (banda +-4) -> tutto
        // trasparente; smoothing 100 (banda +-40) -> alfa intermedio.
        val gray = IntArray(5 * 5) { 0xFFC8C8C8.toInt() }
        assertTrue(SignatureProcessor.computeAlphas(gray, 5, 5, threshold = 185, sharpness = 0).all { it == 0 })
        assertTrue(SignatureProcessor.computeAlphas(gray, 5, 5, threshold = 185, sharpness = 100).all { it in 1..254 })
        // Linea verticale nera di 1px su sfondo bianco: nitida a default.
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        val pixels = IntArray(5 * 5) { white }
        for (y in 0 until 5) pixels[y * 5 + 2] = black
        val sharp = SignatureProcessor.computeAlphas(pixels, 5, 5, threshold = 185, sharpness = 75)
        assertEquals(255, sharp[2 * 5 + 2])
        assertEquals(0, sharp[2 * 5 + 0])
    }

    @Test
    fun `smoothing keeps thin strokes and clears the background`() {
        // Linea verticale di 1px opaca su sfondo trasparente.
        val alphas = IntArray(5 * 5)
        for (y in 0 until 5) alphas[y * 5 + 2] = 255
        val smoothed = SignatureProcessor.smoothAlpha(alphas, 5, 5)
        assertEquals(255, smoothed[2 * 5 + 2])
        assertEquals(0, smoothed[2 * 5 + 0])
        assertEquals(0, smoothed[2 * 5 + 4])
    }

    @Test
    fun `trimBounds finds stroke bounds with padding`() {
        val alphas = IntArray(10 * 10)
        alphas[3 * 10 + 2] = 255
        alphas[5 * 10 + 7] = 255
        val rect = SignatureProcessor.trimBounds(alphas, 10, 10, threshold = 16, padding = 1)
        assertEquals(SignatureProcessor.TrimRect(1, 2, 8, 6), rect)
    }

    @Test
    fun `trimBounds returns null when there is no stroke`() {
        assertNull(SignatureProcessor.trimBounds(IntArray(4 * 4), 4, 4))
    }

    private fun grayPixel(v: Int): Int = 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v

    @Test
    fun `alphaForDrop is transparent near background and opaque for deep ink`() {
        assertEquals(0, SignatureProcessor.alphaForDrop(0, 56, 31))
        assertEquals(0, SignatureProcessor.alphaForDrop(25, 56, 31))
        assertEquals(255, SignatureProcessor.alphaForDrop(87, 56, 31))
        assertEquals(255, SignatureProcessor.alphaForDrop(200, 56, 31))
        assertTrue(SignatureProcessor.alphaForDrop(56, 56, 31) in 1..254)
    }

    @Test
    fun `adaptive alpha clears shadowed paper below absolute threshold`() {
        // Carta grigia 170: con la soglia assoluta 185 sarebbe semi-opaca;
        // rispetto allo sfondo locale non e' nulla: deve essere trasparente.
        val pixels = IntArray(30 * 30) { grayPixel(170) }
        assertTrue(
            "shadowed paper should be fully transparent",
            SignatureProcessor.computeAlphasAdaptive(pixels, 30, 30).all { it == 0 }
        )
    }

    @Test
    fun `adaptive alpha keeps ink on shadowed paper`() {
        val pixels = IntArray(30 * 30) { grayPixel(170) }
        for (y in 0 until 30) pixels[y * 30 + 15] = grayPixel(0)
        val alphas = SignatureProcessor.computeAlphasAdaptive(pixels, 30, 30)
        assertEquals(255, alphas[15 * 30 + 15])
        assertEquals(0, alphas[15 * 30 + 2])
        assertEquals(0, alphas[15 * 30 + 27])
    }

    @Test
    fun `adaptive alpha handles non-uniform background gradient`() {
        // Sfondo da 120 (sinistra) a 238 (destra): la soglia assoluta
        // renderebbe opaca tutta la meta' sinistra; l'alfa locale no.
        val width = 60
        val height = 20
        val pixels = IntArray(width * height) { i -> grayPixel(120 + (i % width) * 2) }
        for (y in 0 until height) pixels[y * width + 30] = grayPixel(0)
        val alphas = SignatureProcessor.computeAlphasAdaptive(pixels, width, height)
        assertEquals(255, alphas[10 * width + 30])
        for (x in 0..19) assertEquals("bg at x=$x", 0, alphas[10 * width + x])
        for (x in 41 until width) assertEquals("bg at x=$x", 0, alphas[10 * width + x])
    }
}
