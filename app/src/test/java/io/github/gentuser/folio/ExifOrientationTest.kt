package io.github.gentuser.folio

import io.github.gentuser.folio.domain.ImageProcessor
import org.junit.Assert.assertEquals
import org.junit.Test

class ExifOrientationTest {

    @Test
    fun `orientationToDegrees maps rotation tags to degrees`() {
        assertEquals(90, ImageProcessor.orientationToDegrees(6))   // ROTATE_90
        assertEquals(180, ImageProcessor.orientationToDegrees(3))  // ROTATE_180
        assertEquals(270, ImageProcessor.orientationToDegrees(8))  // ROTATE_270
    }

    @Test
    fun `orientationToDegrees ignores flips and transposes`() {
        assertEquals(0, ImageProcessor.orientationToDegrees(1)) // NORMAL
        assertEquals(0, ImageProcessor.orientationToDegrees(2)) // MIRROR_HORIZONTAL
        assertEquals(0, ImageProcessor.orientationToDegrees(4)) // MIRROR_VERTICAL
        assertEquals(0, ImageProcessor.orientationToDegrees(5)) // TRANSPOSE
        assertEquals(0, ImageProcessor.orientationToDegrees(7)) // TRANSVERSE
        assertEquals(0, ImageProcessor.orientationToDegrees(0))
    }
}
