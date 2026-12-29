package io.github.gentuser.folio

import io.github.gentuser.folio.domain.BarcodeAction
import io.github.gentuser.folio.domain.BarcodeActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BarcodeActionsTest {

    @Test
    fun `urls open in browser`() {
        assertEquals(BarcodeAction.OPEN_URL, BarcodeActions.actionFor("https://example.com/doc"))
        assertEquals(BarcodeAction.OPEN_URL, BarcodeActions.actionFor("http://example.com"))
        assertEquals("https://example.com/doc", BarcodeActions.openUriFor("https://example.com/doc"))
    }

    @Test
    fun `mailto and tel strip the scheme`() {
        assertEquals(BarcodeAction.OPEN_EMAIL, BarcodeActions.actionFor("mailto:a@b.it"))
        assertEquals("mailto:a@b.it", BarcodeActions.openUriFor("mailto:a@b.it"))
        assertEquals(BarcodeAction.OPEN_PHONE, BarcodeActions.actionFor("tel:+3906123456"))
        assertEquals("tel:+3906123456", BarcodeActions.openUriFor("tel:+3906123456"))
    }

    @Test
    fun `plain text and structured payloads go to clipboard`() {
        assertEquals(BarcodeAction.COPY_TEXT, BarcodeActions.actionFor("FATTURA-12345"))
        assertEquals(BarcodeAction.COPY_TEXT, BarcodeActions.actionFor("BEGIN:VCARD\nFN:Carlo"))
        assertNull(BarcodeActions.openUriFor("FATTURA-12345"))
    }
}
