package io.github.gentuser.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFilter
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.repository.DocumentRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileOutputStream

/**
 * Regressione on-device per i bug di denominazione file per indice:
 * cancellazione + aggiunta pagina non deve sovrascrivere una pagina
 * viva, e lo spostamento di un documento deve spostare i file.
 */
@RunWith(AndroidJUnit4::class)
class RepositoryPageFilesInstrumentedTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repository = DocumentRepository(context)

    private fun writeDummy(file: java.io.File, content: String) {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { it.write(content.toByteArray()) }
    }

    private suspend fun addPageWithUniqueFiles(
        documentId: Long,
        workspace: String,
        content: String
    ): PageEntity {
        val processed = repository.newProcessedFile(documentId, workspace)
        val original = repository.newOriginalFile(documentId, workspace)
        writeDummy(processed, content)
        writeDummy(original, "orig-$content")
        val existing = repository.getPages(documentId)
        val page = PageEntity(
            documentId = documentId,
            pageIndex = (existing.maxOfOrNull { it.pageIndex } ?: -1) + 1,
            originalPath = repository.storedPath(original),
            processedPath = repository.storedPath(processed),
            filter = PageFilter.ORIGINAL,
            format = PageFormat.AUTO,
            orientation = DocumentOrientation.PORTRAIT,
            widthPx = 10,
            heightPx = 10
        )
        repository.addPage(page)
        return repository.getPages(documentId).first { it.processedPath == page.processedPath }
    }

    @Test
    fun addPageAfterDeleteDoesNotOverwriteRemainingPage() = runBlocking {
        val documentId = repository.createDocument("test-unique-files", workspace = "Generale")
        try {
            val a = addPageWithUniqueFiles(documentId, "Generale", "A")
            val b = addPageWithUniqueFiles(documentId, "Generale", "B")
            val c = addPageWithUniqueFiles(documentId, "Generale", "C")
            // Cancellare A e aggiungere una pagina: prima del fix il
            // nuovo file era page_2.jpg, cioe' il file di C.
            repository.deletePage(a) // false: restano pagine, il documento non viene eliminato
            val d = addPageWithUniqueFiles(documentId, "Generale", "D")

            val pages = repository.getPages(documentId)
            assertEquals(3, pages.size)
            assertTrue("C deve sopravvivere", repository.resolveStoredPath(c.processedPath).exists())
            assertTrue("B deve sopravvivere", repository.resolveStoredPath(b.processedPath).exists())
            assertTrue("D deve esistere", repository.resolveStoredPath(d.processedPath).exists())
            assertTrue(
                "C e D devono avere file distinti",
                c.processedPath != d.processedPath
            )
            assertEquals(
                "C",
                String(repository.resolveStoredPath(c.processedPath).readBytes())
            )
            assertEquals(
                "D",
                String(repository.resolveStoredPath(d.processedPath).readBytes())
            )
        } finally {
            runCatching { repository.deleteDocumentWithPages(documentId) }
        }
    }

    @Test
    fun moveDocumentToWorkspaceMovesFilesAndDeletingOldWorkspaceKeepsThem() = runBlocking {
        val documentId = repository.createDocument("test-move-files", workspace = "Ricevute")
        try {
            val page = addPageWithUniqueFiles(documentId, "Ricevute", "PAGE1")
            val oldProcessed = repository.resolveStoredPath(page.processedPath)
            val oldOriginal = repository.resolveStoredPath(page.originalPath)
            assertTrue(oldProcessed.path.contains("/ricevute/"))

            assertTrue(repository.moveDocumentToWorkspace(documentId, "Contratti"))
            val moved = repository.getPages(documentId).single()
            assertTrue("processed deve stare in contratti/", moved.processedPath.contains("/contratti/"))
            assertTrue("original deve stare in contratti/", moved.originalPath.contains("/contratti/"))
            assertTrue(repository.resolveStoredPath(moved.processedPath).exists())
            assertFalse("il vecchio file deve essere spostato, non copiato", oldProcessed.exists())
            assertFalse(oldOriginal.exists())

            // Eliminare Ricevute (ora "vuota") non deve toccare il documento.
            val ricevuteId = repository.getWorkspaceByDisplayName("Ricevute")?.id
            assertTrue(ricevuteId != null)
            assertTrue(repository.deleteWorkspace(ricevuteId!!, moveToGenerale = false))
            assertTrue(
                "il documento spostato deve sopravvivere all'eliminazione dell'area",
                repository.resolveStoredPath(moved.processedPath).exists()
            )
            assertEquals(1, repository.getPages(documentId).size)
        } finally {
            runCatching { repository.deleteDocumentWithPages(documentId) }
        }
    }
}
