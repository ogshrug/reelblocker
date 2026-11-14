package com.reelblocker.system

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.reelblocker.data.AppGraph
import com.reelblocker.detect.RulesStore
import com.reelblocker.policy.Stage
import com.reelblocker.ui.isServiceEnabled
import kotlinx.coroutines.flow.first
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * Runs every ~15 minutes, even when the accessibility service has been killed:
 * - warns with a notification if blocking is off,
 * - rolls the plan over at midnight and posts yesterday's summary once each morning,
 * - checks for updated detection rules once a day (if a rules URL is set).
 */
class WatchdogWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val s0 = AppGraph.settingsStore.data.first()
        if (!s0.onboarded) return Result.success()

        // 1) Blocking off?
        if (isServiceEnabled(ctx) && AppGraph.service != null) Notifier.clearServiceOff(ctx)
        else if (!isServiceEnabled(ctx)) Notifier.serviceOff(ctx)

        // 2) Midnight rollover + morning summary.
        AppGraph.ensureRolledOver()
        val s = AppGraph.settingsStore.data.first()
        val yesterday = AppGraph.today() - 1
        if (s.lastSummaryEpochDay < yesterday && LocalTime.now().hour >= 7) {
            val y = AppGraph.db.stats().get(yesterday)
            if (y != null) {
                val mins = y.shortFormSeconds / 60
                val verdict = when (y.success) { true -> "On track"; false -> "Over budget"; null -> "Done" }
                val budget = y.budgetMinutes?.let { if (it == 0) " (blocked)" else " of $it" } ?: ""
                val next = s.todayPolicy()
                val today = when {
                    next.stage == Stage.FULL_BLOCK || next.stage == Stage.MAX -> "Today: Reels & Shorts blocked."
                    next.budgetMinutes != null -> "Today: ${next.budgetMinutes} min."
                    next.frictionSeconds > 0 -> "Today: ${next.frictionSeconds}s wait before each Reel."
                    else -> "Today: tracking only."
                }
                Notifier.summary(
                    ctx, "$verdict · ${mins} min yesterday$budget",
                    "${y.blocks} blocks, ${y.unlocks} unlocks earned. Streak: ${s.streak} days. $today",
                )
            }
            AppGraph.settingsStore.update { it.copy(lastSummaryEpochDay = yesterday) }
        }

        // 3) Rule updates, once a day.
        if (s.rulesUrl.isNotBlank() && System.currentTimeMillis() - s.lastRulesCheckMs > 24 * 3600_000L) {
            val r = RulesStore.update(ctx, s.rulesUrl)
            AppGraph.settingsStore.update { it.copy(lastRulesCheckMs = System.currentTimeMillis(), lastRulesResult = r.fold({ it }, { "Failed: ${it.message}" })) }
            if (r.getOrNull()?.startsWith("Updated") == true) AppGraph.service?.reloadRules()
        }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.enqueueUniquePeriodicWork(
                "watchdog", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<WatchdogWorker>(15, TimeUnit.MINUTES).build(),
            )
            // Also check right away whenever the app process starts (after a reboot, an update, or opening the app).
            wm.enqueueUniqueWork(
                "watchdog-now", androidx.work.ExistingWorkPolicy.REPLACE,
                androidx.work.OneTimeWorkRequestBuilder<WatchdogWorker>().setInitialDelay(20, TimeUnit.SECONDS).build(),
            )
        }
    }
}

