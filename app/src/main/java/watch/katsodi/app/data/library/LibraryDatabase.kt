package watch.katsodi.app.data.library

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** A room prepared on this device; never sent until published. */
@Entity(tableName = "drafts")
data class DraftEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    /** video | music */
    val format: String,
    /** public | private */
    val visibility: String,
    val url: String,
    /** orbit | wave | moon | sun */
    val art: String,
    /** Empty means "Other". */
    val fandomId: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "saved_rooms")
data class SavedRoomEntity(
    @PrimaryKey val roomId: String,
    val name: String,
    val format: String,
    val visibility: String,
    val fandomId: String,
    val savedAt: Long,
)

@Entity(tableName = "followed_fandoms")
data class FollowedFandomEntity(
    @PrimaryKey val fandomId: String,
    val followedAt: Long,
)

@Dao
interface LibraryDao {
    @Query("SELECT * FROM drafts ORDER BY updatedAt DESC")
    fun drafts(): Flow<List<DraftEntity>>

    @Query("SELECT * FROM drafts WHERE id = :id")
    suspend fun draft(id: String): DraftEntity?

    @Query("SELECT COUNT(*) FROM drafts")
    suspend fun draftCount(): Int

    @Upsert
    suspend fun upsertDraft(draft: DraftEntity)

    @Query("DELETE FROM drafts WHERE id = :id")
    suspend fun deleteDraft(id: String)

    @Query("SELECT * FROM saved_rooms ORDER BY savedAt DESC")
    fun savedRooms(): Flow<List<SavedRoomEntity>>

    @Query("SELECT COUNT(*) FROM saved_rooms")
    suspend fun savedCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveRoom(room: SavedRoomEntity)

    @Query("DELETE FROM saved_rooms WHERE roomId = :roomId")
    suspend fun unsaveRoom(roomId: String)

    @Query("SELECT * FROM followed_fandoms ORDER BY followedAt DESC")
    fun followed(): Flow<List<FollowedFandomEntity>>

    @Query("SELECT COUNT(*) FROM followed_fandoms")
    suspend fun followedCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun follow(fandom: FollowedFandomEntity)

    @Query("DELETE FROM followed_fandoms WHERE fandomId = :fandomId")
    suspend fun unfollow(fandomId: String)
}

/**
 * The local library (drafts, saved rooms, followed fandoms). Version 1;
 * later versions add Room auto-migrations (schemas are exported to app/schemas).
 */
@Database(
    entities = [DraftEntity::class, SavedRoomEntity::class, FollowedFandomEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao
}
