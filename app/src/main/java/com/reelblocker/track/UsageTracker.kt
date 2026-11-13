package com.reelblocker.track

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import com.reelblocker.data.StatsDao
import com.reelblocker.detect.ScreenType
import java.time.LocalDate

/**
 * Times how long the user spends in each tracked screen and keeps today's short-form total
 * in memory, so budget checks never wait on the database.
 */
class UsageTracker(private val dao: StatsDao) {
    private var current: ScreenType = ScreenType.OUTSIDE
    private var since = 0L
    private var day = LocalDate.now().toEpochDay()

    @Volatile var shortFormSecondsToday = 0L
        private set

    suspend fun load() {
        day = LocalDate.now().toEpochDay()
        shortFormSecondsToday = dao.get(day)?.shortFormSeconds ?: 0L
    }

    /** Called on every classification and on the ticker. Returns true if the day changed. */
    suspend fun onScreen(type: ScreenType, now: Long): Boolean {
        val dayChanged = flush(now)
        if (type != current) {
            current = type
            since = now
        }
        return dayChanged
    }

    private suspend fun flush(now: Long): Boolean {
        val today = LocalDate.now().toEpochDay()
        val secs = if (since > 0) ((now - since) / 1000).coerceIn(0, 120) else 0
        if (secs > 0) {
            val reels = if (current == ScreenType.REELS) secs else 0
            val shorts = if (current == ScreenType.SHORTS) secs else 0
            val feed = if (current == ScreenType.IG_FEED) secs else 0
            if (reels + shorts + feed > 0) dao.addTimeSafe(day, reels, shorts, feed)
            shortFormSecondsToday += reels + shorts
            since += secs * 1000
        } else if (since == 0L) {
            since = now
        }
        if (today != day) {
            day = today
            shortFormSecondsToday = 0
            return true
        }
        return false
    }

    companion object {
        val TARGET_PACKAGES = listOf("com.instagram.android", "com.google.android.youtube")

        fun hasUsageAccess(context: Context): Boolean {
            val ops = context.getSystemService(AppOpsManager::class.java)
            val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            return mode == AppOpsManager.MODE_ALLOWED
        }

        /**
         * Average daily foreground minutes in Instagram + YouTube over the last week. We can't see which part
         * of the app was used, so we assume about 60% of that was short-form.
         */
        fun estimateBaselineMinutes(context: Context): Int? {
            if (!hasUsageAccess(context)) return null
            val usm = context.getSystemService(UsageStatsManager::class.java)
            val end = System.currentTimeMillis()
            val start = end - 7L * 24 * 3600 * 1000
            val stats = usm.queryAndAggregateUsageStats(start, end)
            val totalMs = TARGET_PACKAGES.sumOf { stats[it]?.totalTimeInForeground ?: 0L }
            if (totalMs <= 0) return null
            val perDay = totalMs / 7 / 60_000.0
            return (perDay * 0.6).toInt().coerceIn(10, 300)
        }
    }
}
