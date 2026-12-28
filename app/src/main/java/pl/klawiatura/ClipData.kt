package pl.klawiatura

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Jeden wpis schowka. */
@Entity(tableName = "clips", indices = [Index("pinned"), Index("createdAt")])
data class ClipEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val createdAt: Long,
    val pinned: Boolean = false,
)

/**
 * Wpis na liście: tylko początek tekstu. Cały tekst czyta [ClipRepository.fullText],
 * bo Android nie odczyta z bazy wiersza większego niż 2 MB (klawiatura by się zamknęła).
 */
data class ClipItem(
    val id: Long,
    val preview: String,
    val createdAt: Long,
    val pinned: Boolean,
)

@Dao
abstract class ClipDao {
    /** Przypięte zawsze na górze, potem od najnowszych. */
    @Query("SELECT id, substr(text, 1, 501) AS preview, createdAt, pinned FROM clips ORDER BY pinned DESC, createdAt DESC")
    abstract fun observeAll(): Flow<List<ClipItem>>

    /** Fragment tekstu: [count] znaków od znaku [start] (liczonego od 1). Null, gdy wpisu już nie ma. */
    @Query("SELECT substr(text, :start, :count) FROM clips WHERE id = :id")
    abstract suspend fun textPart(id: Long, start: Int, count: Int): String?

    @Query("SELECT id FROM clips WHERE text = :text LIMIT 1")
    abstract suspend fun findIdByText(text: String): Long?

    @Insert
    abstract suspend fun insert(entry: ClipEntry): Long

    @Query("UPDATE clips SET createdAt = :time WHERE id = :id")
    abstract suspend fun touch(id: Long, time: Long)

    @Query("UPDATE clips SET pinned = :pinned WHERE id = :id")
    abstract suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("DELETE FROM clips WHERE id = :id")
    abstract suspend fun delete(id: Long)

    @Query("DELETE FROM clips WHERE pinned = 0")
    abstract suspend fun deleteUnpinned()

    @Query("SELECT COUNT(*) FROM clips")
    abstract suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM clips WHERE pinned = 1")
    abstract suspend fun pinnedCount(): Int

    /** Zostawia tylko [keep] najnowszych nieprzypiętych wpisów. Przypiętych nie rusza. */
    @Query(
        "DELETE FROM clips WHERE pinned = 0 AND id NOT IN " +
            "(SELECT id FROM clips WHERE pinned = 0 ORDER BY createdAt DESC LIMIT :keep)"
    )
    abstract suspend fun keepNewestUnpinned(keep: Int)

    /** Dodaje tekst; jeśli już istnieje, przenosi go na górę (bez duplikatów). */
    @Transaction
    open suspend fun addOrBump(text: String, time: Long, limit: Int) {
        val existing = findIdByText(text)
        if (existing != null) touch(existing, time)
        else insert(ClipEntry(text = text, createdAt = time))
        trim(limit)
    }

    /** Pilnuje limitu: łączna liczba wpisów <= limit, usuwane są najstarsze nieprzypięte. */
    @Transaction
    open suspend fun trim(limit: Int) {
        val keep = (limit - pinnedCount()).coerceAtLeast(0)
        keepNewestUnpinned(keep)
    }
}

@Database(entities = [ClipEntry::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun clipDao(): ClipDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "clipboard.db"
                ).build().also { instance = it }
            }
    }
}

class ClipRepository(context: Context) {
    private val dao = AppDatabase.get(context).clipDao()

    fun observe(): Flow<List<ClipItem>> = dao.observeAll()

    suspend fun add(text: String, limit: Int) {
        if (text.isBlank()) return
        // Znak o kodzie 0 kończyłby tekst w bazie, więc reszta byłaby nie do odczytania
        dao.addOrBump(text.replace("\u0000", ""), System.currentTimeMillis(), limit)
    }

    /** Cały tekst wpisu, bez względu na długość. Null, gdy wpisu już nie ma. */
    suspend fun fullText(id: Long): String? {
        val out = StringBuilder()
        var start = 1
        while (true) {
            val part = dao.textPart(id, start, READ_PART) ?: return null
            out.append(part)
            // Baza liczy emoji jako jeden znak, a Kotlin jako dwa
            if (part.codePointCount(0, part.length) < READ_PART) return out.toString()
            start += READ_PART
        }
    }

    suspend fun setPinned(id: Long, pinned: Boolean, limit: Int) {
        dao.setPinned(id, pinned)
        if (!pinned) dao.trim(limit)
    }

    suspend fun delete(id: Long) = dao.delete(id)
    suspend fun trim(limit: Int) = dao.trim(limit)
    suspend fun clearUnpinned() = dao.deleteUnpinned()
    suspend fun count() = dao.count()
    suspend fun pinnedCount() = dao.pinnedCount()

    companion object {
        private const val READ_PART = 100_000
    }
}
