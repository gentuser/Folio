package io.github.gentuser.folio.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFilter
import io.github.gentuser.folio.data.model.PageFormat

@Entity(
    tableName = "documents",
    indices = [Index(value = ["updatedAt"]), Index(value = ["folder"])]
)
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** Cartella logica (es. "Generale", "Ricevute", "Contratti"). Vuota = "Tutti". */
    val folder: String = "Generale",
    /** Area di lavoro (workspace): specchio di [folder], mantenuto sincronizzato. */
    val workspace: String = "Generale",
    /** Tag separati da virgola, es. "Fiscale, Garanzia". Usati per filtro/ricerca. */
    val tags: String = "",
    /** Testo OCR (Tesseract, on-device) aggregato da tutte le pagine: cercabile in Home. */
    val ocrText: String = "",
    /** True una volta tentata l'indicizzazione OCR (anche se nessun testo trovato). */
    val ocrIndexed: Boolean = false,
    /** Percorso della prima pagina processata, usata come miniatura. Null se vuoto. */
    val thumbnailPath: String? = null,
    val pageCount: Int = 0,
    /** Dimensione totale in byte (file originali + processati + PDF esportato). */
    val totalSizeBytes: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "pages",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["documentId", "pageIndex"])]
)
data class PageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: Long,
    val pageIndex: Int,
    /** Foto/import originale, mai sovrascritta: base per "applica a tutte" e per il refiltraggio. */
    val originalPath: String,
    /** Immagine dopo ritaglio prospettico + filtro (quella esportata nel PDF). */
    val processedPath: String,
    val filter: PageFilter = PageFilter.MAGIC,
    /** Formato selezionato (puo' essere AUTO; l'orientamento risolto e' in [orientation]). */
    val format: PageFormat = PageFormat.AUTO,
    val orientation: DocumentOrientation = DocumentOrientation.PORTRAIT,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val rotationDegrees: Int = 0,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val exposure: Float = 0f,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "workspaces",
    indices = [
        Index(value = ["displayName"], unique = true),
        Index(value = ["folderName"])
    ]
)
data class WorkspaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Nome mostrato in UI, esattamente come scritto dall'utente. */
    val displayName: String,
    /** Nome sicuro della cartella in `filesDir/workspaces/<folderName>/`. */
    val folderName: String,
    /** True se l'apertura dell'area richiede biometria / PIN (BiometricPrompt). */
    val isLocked: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

/** Relazione 1-a-molti Document -> Page per le schermate che ne hanno bisogno. */
data class DocumentWithPages(
    @Embedded val document: DocumentEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "documentId",
        entity = PageEntity::class
    )
    val pages: List<PageEntity>
)
