package com.reelblocker.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** One row per calendar day (epoch day in the local time zone). */
@Entity(tableName = "daily_stats")
data class DailyStats(
    @PrimaryKey val epochDay: Long,
    val reelsSeconds: Long = 0,
    val shortsSeconds: Long = 0,
    val feedSeconds: Long = 0,
    val blocks: Int = 0,
    val nudges: Int = 0,
    val frictions: Int = 0,
    val unlocks: Int = 0,
    /** Filled in at rollover: what the day allowed and whether the user stayed within it. */
    val budgetMinutes: Int? = null,
    val stage: String? = null,
    val success: Boolean? = null,
) {
    val shortFormSeconds get() = reelsSeconds + shortsSeconds
}

@Dao
interface StatsDao {
    @Query("INSERT OR IGNORE INTO daily_stats (epochDay, reelsSeconds, shortsSeconds, feedSeconds, blocks, nudges, frictions, unlocks) VALUES (:day, 0, 0, 0, 0, 0, 0, 0)")
    suspend fun ensure(day: Long)

    @Query("UPDATE daily_stats SET reelsSeconds = reelsSeconds + :reels, shortsSeconds = shortsSeconds + :shorts, feedSeconds = feedSeconds + :feed WHERE epochDay = :day")
    suspend fun addTime(day: Long, reels: Long, shorts: Long, feed: Long)

    @Query("UPDATE daily_stats SET blocks = blocks + :blocks, nudges = nudges + :nudges, frictions = frictions + :frictions, unlocks = unlocks + :unlocks WHERE epochDay = :day")
    suspend fun addCounts(day: Long, blocks: Int, nudges: Int, frictions: Int, unlocks: Int)

    @Query("UPDATE daily_stats SET budgetMinutes = :budget, stage = :stage, success = :success WHERE epochDay = :day")
    suspend fun setOutcome(day: Long, budget: Int?, stage: String, success: Boolean)

    @Query("SELECT * FROM daily_stats WHERE epochDay = :day")
    suspend fun get(day: Long): DailyStats?

    @Query("SELECT * FROM daily_stats WHERE epochDay = :day")
    fun observe(day: Long): Flow<DailyStats?>

    @Query("SELECT * FROM daily_stats WHERE epochDay >= :from ORDER BY epochDay")
    fun observeSince(from: Long): Flow<List<DailyStats>>

    @Transaction
    suspend fun addTimeSafe(day: Long, reels: Long, shorts: Long, feed: Long) {
        ensure(day); addTime(day, reels, shorts, feed)
    }

    @Transaction
    suspend fun addCountsSafe(day: Long, blocks: Int = 0, nudges: Int = 0, frictions: Int = 0, unlocks: Int = 0) {
        ensure(day); addCounts(day, blocks, nudges, frictions, unlocks)
    }
}

@Database(entities = [DailyStats::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun stats(): StatsDao

    companion object {
        fun create(context: Context) =
            Room.databaseBuilder(context, AppDatabase::class.java, "reelblocker.db").build()
    }
}
