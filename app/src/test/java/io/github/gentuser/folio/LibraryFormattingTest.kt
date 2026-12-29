package io.github.gentuser.folio

import io.github.gentuser.folio.ui.components.formatFileSize
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryFormattingTest {

    @Test
    fun `formatFileSize bytes and kilobytes`() {
        assertEquals("0 B", formatFileSize(0))
        assertEquals("512 B", formatFileSize(512))
        assertEquals("1.0 KB", formatFileSize(1024))
        assertEquals("12.5 KB", formatFileSize(12800))
    }

    @Test
    fun `formatFileSize megabytes and gigabytes`() {
        // 1.40625 MB -> arrotondato a 1.4 MB
        assertEquals("1.4 MB", formatFileSize(1_474_560))
        assertEquals("1.0 GB", formatFileSize(1_073_741_824))
    }
}
