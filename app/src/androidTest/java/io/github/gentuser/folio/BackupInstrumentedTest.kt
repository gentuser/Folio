package io.github.gentuser.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFilter
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.domain.BackupManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream

/**
 * Backup cifrato `.folio` end-to-end on-device: export -> import
 * nello stesso archivio (rimappatura id obbligatoria) e rifiuto
 * della password errata.
 */
@RunWith(AndroidJUnit4::class)
class BackupInstrumentedTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repository = DocumentRepository(context)
    private val backup = BackupManager(repository, context.applicationContext as android.app.Application)

    private fun writeDummy(file: java.io.File, content: String) {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { it.write(content.toByteArray()) }
    }

    @Test
    fun exportThenImportRestoresDocumentWithNewIdAndFiles() = runBlocking {
        val before = repository.getAllDocuments().size
        val documentId = repository.createDocument("backup-test-doc", workspace = "Ricevute")
        val processed = repository.newProcessedFile(documentId, "Ricevute")
        val original = repository.newOriginalFile(documentId, "Ricevute")
        writeDummy(processed, "PROCESSED-BYTES")
        writeDummy(original, "ORIGINAL-BYTES")
        repository.addPage(
            PageEntity(
                documentId = documentId,
                pageIndex = 0,
                originalPath = repository.storedPath(original),
                processedPath = repository.storedPath(processed),
                filter = PageFilter.ORIGINAL,
                format = PageFormat.AUTO,
                orientation = DocumentOrientation.PORTRAIT,
                widthPx = 10,
                heightPx = 10
            )
        )
        try {
            val out = ByteArrayOutputStream()
            backup.exportBackup("backup-pass-1", out)
            assertTrue("blob cifrato deve essere non vuoto", out.size() > 100)
            val summary = backup.importBackup(
                ByteArrayInputStream(out.toByteArray()), "backup-pass-1"
            )
            assertTrue(summary.documents >= 1)
            assertTrue(summary.pages >= 1)
            // L'export include TUTTO l'archivio (preesistenti + test):
            // l'import aggiunge una copia di ognuno.
            assertEquals(2 * before + 2, repository.getAllDocuments().size)
            val imported = repository.getAllDocuments().firstOrNull {
                it.title == "backup-test-doc" && it.id != documentId
            } ?: error("documento importato non trovato")
            assertNotEquals(documentId, imported.id)
            val pages = repository.getPages(imported.id)
            assertEquals(1, pages.size)
            assertTrue(
                "path=${pages.single().processedPath} imported=${imported.id} original=$documentId",
                pages.single().processedPath.contains("/${imported.id}/page_")
            )
            assertEquals(
                "PROCESSED-BYTES",
                String(repository.resolveStoredPath(pages.single().processedPath).readBytes())
            )
            assertEquals(
                "ORIGINAL-BYTES",
                String(repository.resolveStoredPath(pages.single().originalPath).readBytes())
            )
        } finally {
            // Pulizia: l'import ha creato copie con id > documentId
            // (id riservati dopo il massimo esistente): rimuovi tutte,
            // incluse le copie dei documenti preesistenti.
            runCatching {
                repository.getAllDocuments()
                    .filter { it.id > documentId }
                    .forEach { repository.deleteDocumentWithPages(it.id) }
            }
            runCatching { repository.deleteDocumentWithPages(documentId) }
        }
    }

    @Test
    fun importWithWrongPasswordIsRejectedAndDoesNotTouchDatabase() = runBlocking {
        val before = repository.getAllDocuments().size
        val out = ByteArrayOutputStream()
        backup.exportBackup("right-pass-1", out)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                backup.importBackup(ByteArrayInputStream(out.toByteArray()), "wrong-pass-1")
            }
        }
        assertEquals(before, repository.getAllDocuments().size)
    }

    @Test
    fun workspaceLockSurvivesExportImportRoundTrip() = runBlocking {
        val workspace = repository.getWorkspaceByDisplayName("Ricevute") ?: error("Ricevute assente")
        val original = workspace.isLocked
        try {
            repository.setWorkspaceLockedById(workspace.id, true)
            val out = ByteArrayOutputStream()
            backup.exportBackup("lock-pass-1", out)
            val summary = backup.importBackup(
                ByteArrayInputStream(out.toByteArray()), "lock-pass-1"
            )
            assertTrue("workspaces=${summary.workspaces}", summary.workspaces >= 4)
            assertTrue(
                "Ricevute deve restare bloccata dopo il ripristino",
                repository.getLockedWorkspaceNames().any { it.equals("Ricevute", ignoreCase = true) }
            )
        } finally {
            repository.setWorkspaceLockedById(workspace.id, original)
        }
    }
}
