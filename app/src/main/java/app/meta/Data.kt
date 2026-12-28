package app.meta

import android.content.Context
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import kotlinx.coroutines.flow.Flow

val Context.prefs by preferencesDataStore("settings")
val FIRST = intPreferencesKey("first")
val MIN = intPreferencesKey("min")
val MAX = intPreferencesKey("max")
val FROM = intPreferencesKey("from")
val TO = intPreferencesKey("to")

@Entity
data class Reflection(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long = System.currentTimeMillis(),
    val question: String,
    val answer: String,
    val app: String,
    val sessionMinutes: Int,
    val content: String = ""
)

// AI interpretations live apart from the user's own words.
@Entity
data class Insight(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long = System.currentTimeMillis(),
    val kind: String,
    val text: String
)

@Dao
interface ReflectionDao {
    @Insert suspend fun add(r: Reflection)
    @Query("SELECT * FROM Reflection ORDER BY time DESC") fun all(): Flow<List<Reflection>>
    @Query("SELECT question FROM Reflection ORDER BY time DESC LIMIT 8") suspend fun recent(): List<String>
    @Delete suspend fun delete(r: Reflection)
    @Query("SELECT * FROM Insight ORDER BY time DESC") fun insights(): Flow<List<Insight>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(i: Insight)
    @Delete suspend fun delete(i: Insight)
    @Query("DELETE FROM Reflection") suspend fun clearReflections()
    @Query("DELETE FROM Insight") suspend fun clearInsights()
}

@Database(entities = [Reflection::class, Insight::class], version = 2, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun dao(): ReflectionDao
    companion object {
        @Volatile private var db: Db? = null
        fun get(c: Context) = db ?: synchronized(this) {
            db ?: Room.databaseBuilder(c.applicationContext, Db::class.java, "diary").addMigrations(UPGRADE).build().also { db = it }
        }
    }
}

// Deterministic fallback; Phase 2 replaces this with local AI.
val QUESTIONS = listOf(
    "What were you doing before you opened this app?",
    "What are you hoping the next few videos will give you?",
    "What might you be putting off right now?",
    "Is this satisfying, or only stimulating? How can you tell?",
    "Did you decide to keep watching, or did it just continue?",
    "How has your mood changed since you started scrolling?",
    "What was the strongest claim you just saw, and what supports it?",
    "What did a recent creator assume you already believed?",
    "What evidence would change your mind about something you just agreed with?",
    "Which video tried hardest to make you feel something, and how?",
    "Who would disagree with something you just watched, and what is their best point?",
    "What from this session is worth remembering tomorrow? Explain it in your own words."
)

val UPGRADE = object : androidx.room.migration.Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Reflection ADD COLUMN content TEXT NOT NULL DEFAULT ''")
        db.execSQL("CREATE TABLE IF NOT EXISTS Insight (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, time INTEGER NOT NULL, kind TEXT NOT NULL, text TEXT NOT NULL)")
    }
}
