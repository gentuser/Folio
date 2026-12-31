package io.github.gentuser.folio

import io.github.gentuser.folio.domain.BackupCrypto
import io.github.gentuser.folio.domain.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCryptoTest {

    @Test
    fun `encrypt then decrypt round-trips`() {
        val plain = byteArrayOf(0, 1, 2, 42, 0xFF.toByte(), 99)
        val blob = BackupCrypto.encrypt(plain, "correct horse")
        assertNotEquals(plain.toList(), blob.toList())
        assertArrayEquals(plain, BackupCrypto.decrypt(blob, "correct horse"))
    }

    @Test
    fun `wrong password is rejected`() {
        val blob = BackupCrypto.encrypt("secret".toByteArray(), "password123")
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt(blob, "password124")
        }
    }

    @Test
    fun `tampered ciphertext is rejected`() {
        val blob = BackupCrypto.encrypt("secret".toByteArray(), "password123")
        val tampered = blob.copyOf()
        tampered[tampered.size - 1] = (tampered[tampered.size - 1].toInt() xor 1).toByte()
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt(tampered, "password123")
        }
    }

    @Test
    fun `bad magic and short inputs are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt(byteArrayOf(1, 2, 3), "password123")
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt(ByteArray(60) { 0 }, "password123")
        }
    }

    @Test
    fun `short passwords are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.encrypt(byteArrayOf(1), "12345")
        }
    }

    @Test
    fun `same plaintext encrypts differently (random salt and iv)`() {
        val a = BackupCrypto.encrypt("x".toByteArray(), "password123")
        val b = BackupCrypto.encrypt("x".toByteArray(), "password123")
        assertNotEquals(a.toList(), b.toList())
        assertArrayEquals("x".toByteArray(), BackupCrypto.decrypt(a, "password123"))
        assertArrayEquals("x".toByteArray(), BackupCrypto.decrypt(b, "password123"))
    }

    @Test
    fun `zip round-trips entries`() {
        val entries = listOf(
            "manifest.json" to """{"format":"folio-backup","version":1}""".toByteArray(),
            "files/workspaces/ricevute/documents/1/page_1.jpg" to byteArrayOf(9, 8, 7)
        )
        val unzipped = BackupCrypto.unzip(BackupCrypto.zip(entries))
        assertEquals(entries.map { it.first }, unzipped.map { it.first })
        entries.zip(unzipped).forEach { (expected, actual) ->
            assertArrayEquals(expected.second, actual.second)
        }
    }

    @Test
    fun `zip entry name mapping guards against zip-slip`() {
        assertEquals(
            "files/workspaces/ricevute/documents/1/page_1.jpg",
            BackupCrypto.zipEntryNameForStoredPath("workspaces/ricevute/documents/1/page_1.jpg")
        )
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.zipEntryNameForStoredPath("../escape.jpg")
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.zipEntryNameForStoredPath("/absolute.jpg")
        }
        assertEquals(
            "workspaces/ricevute/documents/1/page_1.jpg",
            BackupCrypto.storedPathForZipEntry("files/workspaces/ricevute/documents/1/page_1.jpg")
        )
        assertNull(BackupCrypto.storedPathForZipEntry("files/../escape.jpg"))
        assertNull(BackupCrypto.storedPathForZipEntry("manifest.json"))
    }

    @Test
    fun `json round-trips nested structures and escapes`() {
        val value = Json.obj(
            "format" to Json.str("folio-backup"),
            "version" to Json.num(1),
            "count" to Json.num(3L),
            "ratio" to Json.num(1.5f),
            "locked" to Json.bool(true),
            "missing" to Json.str(null),
            "tags" to Json.arr(listOf(Json.str("a\"b\\c\n"), Json.str("café"))),
            "doc" to Json.obj("title" to Json.str("Contratto \"A\""), "pages" to Json.num(2))
        )
        val parsed = Json.parse(Json.write(value))
        assertEquals("folio-backup", ((parsed as Json.Value.Obj)["format"] as Json.Value.Str).text)
        assertEquals(3L, ((parsed["count"]) as Json.Value.Num).asLong())
        assertEquals(2, (((parsed["doc"] as Json.Value.Obj)["pages"]) as Json.Value.Num).asInt())
        assertEquals(
            listOf("a\"b\\c\n", "café"),
            ((parsed["tags"] as Json.Value.Arr).items.map { (it as Json.Value.Str).text })
        )
        assertEquals(Json.Value.Null, parsed["missing"])
    }

    @Test
    fun `json parser rejects trailing garbage`() {
        assertThrows(IllegalArgumentException::class.java) { Json.parse("{} extra") }
        assertThrows(IllegalArgumentException::class.java) { Json.parse("{\"a\":}") }
    }
}
