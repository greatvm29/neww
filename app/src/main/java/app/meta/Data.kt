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

@Entity
data class Reflection(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long = System.currentTimeMillis(),
    val question: String,
    val answer: String,
    val app: String,
    val sessionMinutes: Int
)

@Dao
interface ReflectionDao {
    @Insert suspend fun add(r: Reflection)
    @Query("SELECT * FROM Reflection ORDER BY time DESC") fun all(): Flow<List<Reflection>>
    @Query("SELECT question FROM Reflection ORDER BY time DESC LIMIT 8") suspend fun recent(): List<String>
    @Delete suspend fun delete(r: Reflection)
}

@Database(entities = [Reflection::class], version = 1, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun dao(): ReflectionDao
    companion object {
        @Volatile private var db: Db? = null
        fun get(c: Context) = db ?: synchronized(this) {
            db ?: Room.databaseBuilder(c.applicationContext, Db::class.java, "diary").build().also { db = it }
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
