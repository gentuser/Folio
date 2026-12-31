package io.github.gentuser.folio.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFilter
import io.github.gentuser.folio.data.model.PageFormat

/** Gli enum sono persistiti per nome: leggibili, stabili e sicuri per migrazioni future. */
class Converters {
    @TypeConverter
    fun fromPageFilter(value: PageFilter?): String? = value?.name

    @TypeConverter
    fun toPageFilter(value: String?): PageFilter? = value?.let { PageFilter.valueOf(it) }

    @TypeConverter
    fun fromPageFormat(value: PageFormat?): String? = value?.name

    @TypeConverter
    fun toPageFormat(value: String?): PageFormat? = value?.let { PageFormat.valueOf(it) }

    @TypeConverter
    fun fromOrientation(value: DocumentOrientation?): String? = value?.name

    @TypeConverter
    fun toOrientation(value: String?): DocumentOrientation? =
        value?.let { DocumentOrientation.valueOf(it) }
}

@Database(
    entities = [DocumentEntity::class, PageEntity::class, WorkspaceEntity::class],
    version = 6,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun workspaceDao(): WorkspaceDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "docuflow.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .addCallback(
                        object : RoomDatabase.Callback() {
                            override fun onCreate(db: SupportSQLiteDatabase) {
                                super.onCreate(db)
                                val now = System.currentTimeMillis()
                                listOf(
                                    "Generale" to "generale",
                                    "Ricevute" to "ricevute",
                                    "Contratti" to "contratti",
                                    "Note" to "note"
                                ).forEach { (display, folder) ->
                                    db.execSQL(
                                        "INSERT OR IGNORE INTO `workspaces` " +
                                            "(`displayName`, `folderName`, `createdAt`) VALUES (?, ?, ?)",
                                        arrayOf<Any>(display, folder, now)
                                    )
                                }
                            }
                        }
                    )
                    .build().also { instance = it }
            }
        }

        /** v1 -> v2: colonna `totalSizeBytes` per l'ordinamento "Grandezza". */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `documents` ADD COLUMN `totalSizeBytes` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        /** v2 -> v3: aree di lavoro (`workspace`, specchio di `folder`) e `tags`. Mai distruttiva. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `documents` ADD COLUMN `workspace` TEXT NOT NULL DEFAULT 'Generale'"
                )
                db.execSQL(
                    "ALTER TABLE `documents` ADD COLUMN `tags` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL("UPDATE `documents` SET `workspace` = `folder` WHERE `workspace` = 'Generale'")
            }
        }

        /**
         * v3 -> v4: tabella dedicata `workspaces`. Mai distruttiva: i default
         * vengono seminati con `folderName` derivato dalla regola corrente,
         * poi le aree gia' usate dai documenti (folderName = valore storico
         * della colonna, cioe' il nome della cartella esistente su disco).
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `workspaces` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`displayName` TEXT NOT NULL, " +
                        "`folderName` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_workspaces_displayName` " +
                        "ON `workspaces` (`displayName`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_workspaces_folderName` " +
                        "ON `workspaces` (`folderName`)"
                )
                val now = System.currentTimeMillis()
                listOf(
                    "Generale" to "generale",
                    "Ricevute" to "ricevute",
                    "Contratti" to "contratti",
                    "Note" to "note"
                ).forEach { (display, folder) ->
                    db.execSQL(
                        "INSERT OR IGNORE INTO `workspaces` " +
                            "(`displayName`, `folderName`, `createdAt`) VALUES (?, ?, ?)",
                        arrayOf<Any>(display, folder, now)
                    )
                }
                db.execSQL(
                    "INSERT INTO `workspaces` (`displayName`, `folderName`, `createdAt`) " +
                        "SELECT DISTINCT `workspace`, `workspace`, strftime('%s','now') * 1000 " +
                        "FROM `documents` WHERE trim(`workspace`) != '' AND NOT EXISTS " +
                        "(SELECT 1 FROM `workspaces` w WHERE w.`displayName` = `documents`.`workspace` COLLATE NOCASE)"
                )
            }
        }

        /**
         * v4 -> v5: indicizzazione OCR per la ricerca Home. Mai distruttiva:
         * documenti esistenti partono non indicizzati e vengono elaborati
         * in background alla prossima apertura della Home.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `documents` ADD COLUMN `ocrText` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE `documents` ADD COLUMN `ocrIndexed` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        /** v5 -> v6: blocco per workspace con biometria/PIN. Mai distruttiva. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `workspaces` ADD COLUMN `isLocked` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }
    }
}
