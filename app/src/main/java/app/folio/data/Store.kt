package app.folio.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * What Folio remembers about a file. The key is its name and size, so a file opened from a messenger and the same
 * file found on the phone share one record.
 */
@Entity
data class FileRecord(
    @PrimaryKey val key: String,
    val openedAt: Long = 0,
    val favourite: Boolean = false,
    val page: Int = 0,
    val pages: Int = 0,
    /** A place inside a document without pages, as the web viewer names it. */
    val place: String? = null,
)

@Dao
abstract class RecordDao {
    @Query("SELECT * FROM FileRecord")
    abstract fun all(): Flow<List<FileRecord>>

    @Query("SELECT * FROM FileRecord WHERE `key` = :key")
    abstract suspend fun get(key: String): FileRecord?

    @Upsert
    abstract suspend fun put(record: FileRecord)

    @Transaction
    open suspend fun update(key: String, change: (FileRecord) -> FileRecord) = put(change(get(key) ?: FileRecord(key)))
}

@Database(entities = [FileRecord::class], version = 1, exportSchema = false)
abstract class Store : RoomDatabase() {
    abstract fun records(): RecordDao

    companion object {
        @Volatile private var instance: Store? = null

        fun get(context: Context): Store = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, Store::class.java, "folio.db").build()
                .also { instance = it }
        }
    }
}

fun recordKey(name: String, size: Long) = "$name|$size"
