package io.github.gentuser.folio

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFilter
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.ui.screens.DocumentDetailScreen
import io.github.gentuser.folio.ui.screens.DocumentDetailViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.FileOutputStream

/**
 * Test on-device del riordino pagine: long-press + drag della
 * prima card sulla seconda deve persistere l'ordine [B, A, C]
 * (gestore detectDragGesturesAfterLongPress + reorderPageTo).
 *
 * Seed e verifica finale in runBlocking separati: il corpo Compose
 * NON deve girare dentro runBlocking (bloccherebbe il main thread
 * e la composizione non avanzerebbe).
 */
class PageReorderGestureInstrumentedTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repository = DocumentRepository(context)

    private fun writeDummy(file: java.io.File, content: String) {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { it.write(content.toByteArray()) }
    }

    private suspend fun addPage(documentId: Long, content: String): PageEntity {
        val processed = repository.newProcessedFile(documentId, "Generale")
        val original = repository.newOriginalFile(documentId, "Generale")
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
    fun longPressDragFirstPageOntoSecondReordersPersistedPages() {
        val seeded = runBlocking {
            val documentId = repository.createDocument("test-reorder-gesture", workspace = "Generale")
            Triple(
                documentId,
                addPage(documentId, "A"),
                addPage(documentId, "B")
            ).let { (id, a, b) ->
                val c = addPage(id, "C")
                id to listOf(a, b, c)
            }
        }
        val (documentId, pages) = seeded
        val (a, b, c) = pages
        try {
            val vm = DocumentDetailViewModel(
                repository,
                context.applicationContext as android.app.Application,
                documentId
            )
            composeRule.setContent {
                DocumentDetailScreen(
                    documentId = documentId,
                    onBack = {},
                    onAddPage = {},
                    viewModel = vm
                )
            }
            fun pageDesc(n: Int) = context.getString(R.string.page_number, n)
            composeRule.waitUntil(timeoutMillis = 10_000) {
                runCatching {
                    composeRule.onNodeWithContentDescription(pageDesc(1)).assertIsDisplayed()
                    true
                }.getOrDefault(false)
            }
            composeRule.onNodeWithContentDescription(pageDesc(3)).assertIsDisplayed()

            val firstNode = composeRule.onNodeWithContentDescription(pageDesc(1)).fetchSemanticsNode()
            val secondNode = composeRule.onNodeWithContentDescription(pageDesc(2)).fetchSemanticsNode()
            val target = Offset(
                secondNode.positionInRoot.x + secondNode.size.width / 2f - firstNode.positionInRoot.x,
                secondNode.positionInRoot.y + secondNode.size.height / 2f - firstNode.positionInRoot.y
            )
            composeRule.onNodeWithContentDescription(pageDesc(1)).performTouchInput {
                down(Offset(firstNode.size.width / 2f, firstNode.size.height / 2f))
                advanceEventTime(700)
                moveTo(target)
                advanceEventTime(100)
                up()
            }
            composeRule.waitForIdle()

            val ordered = runBlocking {
                repository.getPages(documentId).sortedBy { it.pageIndex }.map { it.id }
            }
            assertEquals(listOf(b.id, a.id, c.id), ordered)
        } finally {
            runBlocking { runCatching { repository.deleteDocumentWithPages(documentId) } }
        }
    }
}
