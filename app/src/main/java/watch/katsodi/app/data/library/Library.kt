package watch.katsodi.app.data.library

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import java.io.File
import java.util.UUID

/** How the library opened (spec §7.9). */
enum class LibraryHealth { Ok, Recovered, Unavailable }

/** The outcome of a library write that has a limit. */
enum class LibraryWrite { Done, Full, Unavailable }

/**
 * The local library. Opens with PRAGMA quick_check; a corrupt file is kept
 * as library.corrupt-<timestamp>.sqlite and a new one is created.
 */
class Library private constructor(private val dao: LibraryDao?, health: LibraryHealth) {
    private val _health = MutableStateFlow(health)
    val health: StateFlow<LibraryHealth> = _health.asStateFlow()

    /** The "recovered" notice is shown once. */
    fun acknowledgeRecovery() {
        if (_health.value == LibraryHealth.Recovered) _health.value = LibraryHealth.Ok
    }

    val drafts: Flow<List<DraftEntity>> = dao?.drafts() ?: flowOf(emptyList())
    val savedRooms: Flow<List<SavedRoomEntity>> = dao?.savedRooms() ?: flowOf(emptyList())
    val followed: Flow<List<FollowedFandomEntity>> = dao?.followed() ?: flowOf(emptyList())

    suspend fun draft(id: String): DraftEntity? = dao?.draft(id)

    /** Saves a new draft (id null) or updates one. */
    suspend fun saveDraft(draft: DraftEntity): LibraryWrite {
        val dao = dao ?: return LibraryWrite.Unavailable
        val exists = dao.draft(draft.id) != null
        if (!exists && dao.draftCount() >= MAX_DRAFTS) return LibraryWrite.Full
        dao.upsertDraft(draft.copy(updatedAt = System.currentTimeMillis()))
        return LibraryWrite.Done
    }

    suspend fun deleteDraft(id: String) {
        dao?.deleteDraft(id)
    }

    suspend fun saveRoom(room: SavedRoomEntity): LibraryWrite {
        val dao = dao ?: return LibraryWrite.Unavailable
        if (dao.savedCount() >= MAX_SAVED) return LibraryWrite.Full
        dao.saveRoom(room)
        return LibraryWrite.Done
    }

    suspend fun unsaveRoom(roomId: String) {
        dao?.unsaveRoom(roomId)
    }

    suspend fun follow(fandomId: String): LibraryWrite {
        val dao = dao ?: return LibraryWrite.Unavailable
        if (dao.followedCount() >= MAX_FOLLOWED) return LibraryWrite.Full
        dao.follow(FollowedFandomEntity(fandomId, System.currentTimeMillis()))
        return LibraryWrite.Done
    }

    suspend fun unfollow(fandomId: String) {
        dao?.unfollow(fandomId)
    }

    companion object {
        const val MAX_DRAFTS = 100
        const val MAX_SAVED = 500
        const val MAX_FOLLOWED = 200
        private const val NAME = "library.db"

        fun newDraftId(): String = UUID.randomUUID().toString()

        fun open(context: Context): Library {
            val file = context.getDatabasePath(NAME)
            var health = LibraryHealth.Ok
            if (file.exists() && !passesQuickCheck(file)) {
                val kept = File(file.parentFile, "library.corrupt-${System.currentTimeMillis()}.sqlite")
                if (!file.renameTo(kept)) file.delete()
                File(file.path + "-wal").delete()
                File(file.path + "-shm").delete()
                File(file.path + "-journal").delete()
                health = LibraryHealth.Recovered
            }
            return try {
                val database = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME).build()
                // Open now, so a failure shows as "unavailable" rather than on first use.
                database.openHelper.writableDatabase
                Library(database.dao(), health)
            } catch (_: Exception) {
                Library(null, LibraryHealth.Unavailable)
            }
        }

        private fun passesQuickCheck(file: File): Boolean = try {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("PRAGMA quick_check", null).use { cursor ->
                    cursor.moveToFirst() && cursor.getString(0) == "ok"
                }
            }
        } catch (_: Exception) {
            false
        }
    }
}
