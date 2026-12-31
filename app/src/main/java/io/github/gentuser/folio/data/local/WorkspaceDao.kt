package io.github.gentuser.folio.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Tabella dedicata delle aree di lavoro: fonte di verita' per Home e Impostazioni. */
@Dao
interface WorkspaceDao {

    @Query("SELECT * FROM workspaces ORDER BY createdAt ASC, id ASC")
    fun observeAll(): Flow<List<WorkspaceEntity>>

    @Query("SELECT * FROM workspaces ORDER BY createdAt ASC, id ASC")
    suspend fun getAll(): List<WorkspaceEntity>

    @Query("SELECT * FROM workspaces WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): WorkspaceEntity?

    @Query("SELECT * FROM workspaces WHERE displayName = :name COLLATE NOCASE LIMIT 1")
    suspend fun getByDisplayName(name: String): WorkspaceEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(workspace: WorkspaceEntity): Long

    @Update
    suspend fun update(workspace: WorkspaceEntity)

    @Query("DELETE FROM workspaces WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** Nome delle aree bloccate (accesso con biometria / PIN). */
    @Query("SELECT displayName FROM workspaces WHERE isLocked = 1")
    suspend fun getLockedDisplayNames(): List<String>

    @Query("UPDATE workspaces SET isLocked = :locked WHERE id = :id")
    suspend fun setLocked(id: Long, locked: Boolean)
}
