package com.reelblocker.data

import android.app.Application
import com.reelblocker.policy.PlanEngine
import com.reelblocker.service.ReelBlockerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

/** Tiny service locator: one settings store, one database, one app-wide scope. */
object AppGraph {
    lateinit var app: Application
        private set
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var db: AppDatabase
        private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var settings: StateFlow<Settings>
        private set
    /** False until DataStore has delivered the stored settings once. */
    lateinit var settingsLoaded: StateFlow<Boolean>
        private set

    /** The running accessibility service, if enabled. Used by the developer tools. */
    @Volatile var service: ReelBlockerService? = null

    fun init(app: Application) {
        this.app = app
        settingsStore = SettingsStore(app)
        db = AppDatabase.create(app)
        settings = settingsStore.data.stateIn(scope, SharingStarted.Eagerly, Settings())
        settingsLoaded = settingsStore.data.map { true }.stateIn(scope, SharingStarted.Eagerly, false)
    }

    fun today(): Long = LocalDate.now().toEpochDay()
    fun minuteOfDay(): Int = LocalTime.now().let { it.hour * 60 + it.minute }

    fun update(transform: (Settings) -> Settings) {
        scope.launch { settingsStore.update { transform(it) } }
    }

    /** Grant an unlock (earned challenge or Post Mode) and count it. */
    suspend fun grantUnlock(minutes: Int, label: String) {
        val until = System.currentTimeMillis() + minutes * 60_000L
        settingsStore.update { it.copy(unlockUntilMs = maxOf(it.unlockUntilMs, until), unlockLabel = label) }
        db.stats().addCountsSafe(today(), unlocks = 1)
    }

    suspend fun unlocksUsedToday(): Int = db.stats().get(today())?.unlocks ?: 0

    /**
     * Close every finished day since the last rollover: judge it, record the outcome,
     * advance the plan one step per successful day and update the streak.
     */
    suspend fun ensureRolledOver() {
        val today = today()
        settingsStore.update { s0 ->
            var s = s0
            if (!s.onboarded) return@update s
            if (s.lastRolloverEpochDay < 0) return@update s.copy(lastRolloverEpochDay = today)
            var day = s.lastRolloverEpochDay
            while (day < today) {
                val policy = s.todayPolicy()
                val used = ((db.stats().get(day)?.shortFormSeconds ?: 0L) / 60).toInt()
                val ok = PlanEngine.daySucceeded(policy, used)
                db.stats().ensure(day)
                db.stats().setOutcome(day, policy.budgetMinutes, policy.stage.name, ok)
                val step = if (s.mode == PlanMode.TAPER)
                    PlanEngine.nextStep(s.planConfig, s.planStep, ok, s.advanceRegardless) else s.planStep
                val streak = if (ok) s.streak + 1 else 0
                s = s.copy(planStep = step, streak = streak, bestStreak = maxOf(s.bestStreak, streak))
                day++
            }
            s.copy(lastRolloverEpochDay = today)
        }
    }
}

class ReelBlockerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
        com.reelblocker.system.Notifier.createChannels(this)
        com.reelblocker.system.WatchdogWorker.schedule(this)
    }
}
