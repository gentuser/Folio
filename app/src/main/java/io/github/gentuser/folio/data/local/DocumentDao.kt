package io.github.gentuser.folio.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {

    // --- Documenti -------------------------------------------------------

    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    fun observeAllDocuments(): Flow<List<DocumentEntity>>

    @Query(
        "SELECT * FROM documents WHERE title LIKE '%' || :query || '%' " +
            "OR tags LIKE '%' || :query || '%' ORDER BY updatedAt DESC"
    )
    fun searchDocuments(query: String): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE folder = :folder ORDER BY updatedAt DESC")
    fun observeDocumentsByFolder(folder: String): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :id LIMIT 1")
    fun observeDocumentById(id: Long): Flow<DocumentEntity?>

    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    suspend fun getAllDocuments(): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE id = :id LIMIT 1")
    suspend fun getDocumentById(id: Long): DocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(document: DocumentEntity): Long

    @Update
    suspend fun updateDocument(document: DocumentEntity)

    /** L'eliminazione delle pagine figlie avviene in cascata (FK CASCADE). */
    @Delete
    suspend fun deleteDocument(document: DocumentEntity)

    @Query("SELECT COUNT(*) FROM pages WHERE documentId = :documentId")
    suspend fun countPages(documentId: Long): Int

    /** Documenti orfani senza alcuna pagina (card fantasma con "0 pagine"). */
    @Query(
        "SELECT * FROM documents d WHERE NOT EXISTS " +
            "(SELECT 1 FROM pages p WHERE p.documentId = d.id)"
    )
    suspend fun findOrphanDocuments(): List<DocumentEntity>

    @Query("DELETE FROM documents WHERE id = :documentId")
    suspend fun deleteDocumentById(documentId: Long)

    // --- Aree di lavoro / workspace ---------------------------------------
    // Le aree vive in WorkspaceDao; qui restano solo conteggi e rinomina
    // in massa dei riferimenti DocumentEntity.workspace/folder.

    @Query(
        "UPDATE documents SET folder = :newName, workspace = :newName, " +
            "updatedAt = :timestamp WHERE folder = :oldName COLLATE NOCASE " +
            "OR workspace = :oldName COLLATE NOCASE"
    )
    suspend fun renameWorkspaceForDocuments(
        oldName: String,
        newName: String,
        timestamp: Long = System.currentTimeMillis()
    )

    @Query("SELECT * FROM documents WHERE workspace = :name COLLATE NOCASE OR folder = :name COLLATE NOCASE")
    suspend fun getDocumentsByWorkspace(name: String): List<DocumentEntity>

    @Query("SELECT * FROM pages")
    suspend fun getAllPages(): List<PageEntity>

    @Query("SELECT COUNT(*) FROM documents WHERE workspace = :workspace")
    suspend fun countDocumentsByWorkspace(workspace: String): Int

    @Query("SELECT COALESCE(SUM(totalSizeBytes), 0) FROM documents WHERE workspace = :workspace")
    suspend fun sumSizeByWorkspace(workspace: String): Long

    @Query(
        "UPDATE documents SET folder = :workspace, workspace = :workspace, " +
            "updatedAt = :timestamp WHERE id = :documentId"
    )
    suspend fun updateWorkspace(documentId: Long, workspace: String, timestamp: Long = System.currentTimeMillis())

    @Query(
        "UPDATE documents SET tags = :tags, updatedAt = :timestamp WHERE id = :documentId"
    )
    suspend fun updateTags(documentId: Long, tags: String, timestamp: Long = System.currentTimeMillis())

    @Query(
        "UPDATE documents SET ocrText = :ocrText, ocrIndexed = 1 WHERE id = :documentId"
    )
    suspend fun updateOcrText(documentId: Long, ocrText: String)

    /**
     * Documenti da indicizzare OCR: mai elaborati, oppure gia' marcati
     * ma con testo vuoto (indicizzati quando i modelli `tessdata`
     * mancavano: riprovati finche' i modelli sono disponibili, vedi
     * [OcrIndexer]). Un documento con testo non vuoto non viene mai
     * riprovato.
     */
    @Query(
        "SELECT * FROM documents WHERE ocrIndexed = 0 OR ocrText = '' " +
            "ORDER BY updatedAt DESC"
    )
    suspend fun getDocumentsNeedingOcr(): List<DocumentEntity>

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY pageIndex ASC")
    fun observePages(documentId: Long): Flow<List<PageEntity>>

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY pageIndex ASC")
    suspend fun getPages(documentId: Long): List<PageEntity>

    @Query("SELECT * FROM documents WHERE id = :documentId")
    fun observeDocumentWithPages(documentId: Long): Flow<DocumentWithPages>

    // --- Pagine ----------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPage(page: PageEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPages(pages: List<PageEntity>)

    @Update
    suspend fun updatePage(page: PageEntity)

    @Delete
    suspend fun deletePage(page: PageEntity)

    @Query("DELETE FROM pages WHERE documentId = :documentId")
    suspend fun deleteAllPages(documentId: Long)
}
