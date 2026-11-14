package com.reelblocker.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.reelblocker.challenge.AiConfig
import com.reelblocker.challenge.AiProvider
import com.reelblocker.challenge.Exercise
import com.reelblocker.policy.DayPolicy
import com.reelblocker.policy.ManualAction
import com.reelblocker.policy.PlanConfig
import com.reelblocker.policy.PlanEngine
import com.reelblocker.policy.SleepSchedule
import com.reelblocker.policy.Targets
import com.reelblocker.system.KeyCipher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class PlanMode { TAPER, MANUAL }
enum class ChallengeKind(val title: String) { PUSHUPS("Push-ups"), SQUATS("Squats") }

data class Settings(
    val onboarded: Boolean = false,
    val mode: PlanMode = PlanMode.TAPER,

    val manageReels: Boolean = true,
    val manageShorts: Boolean = true,
    val blockFeed: Boolean = false,
    val blockExplore: Boolean = false,
    /** Cover the Reels/Shorts tab buttons while short-form is blocked. */
    val hideTabButtons: Boolean = true,
    /** Remove Shorts tiles from YouTube's feeds by pressing YouTube's own "Show fewer Shorts". */
    val removeFeedShorts: Boolean = true,

    val manualAction: ManualAction = ManualAction.BLOCK,
    val manualLimitMinutes: Int = 20,
    val manualFrictionSeconds: Int = 15,

    val baselineMinutes: Int = 60,
    val taperWeeks: Int = 4,
    val planStartEpochDay: Long = -1,
    val planStep: Int = 0,
    val advanceRegardless: Boolean = false,
    val maxOptIn: Boolean = false,
    val lastRolloverEpochDay: Long = -1,
    val streak: Int = 0,
    val bestStreak: Int = 0,

    val strictMode: Boolean = false,
    /** Strict mode: when the 10-minute cooldown to loosen settings was requested (0 = never). */
    val settingsUnlockRequestedAt: Long = 0,

    /** Everything is allowed until this time (earned challenge or Post Mode). */
    val unlockUntilMs: Long = 0,
    val unlockLabel: String = "",
    val postModeMinutes: Int = 10,

    val sleepEnabled: Boolean = false,
    val bedMinute: Int = 23 * 60,
    val wakeMinute: Int = 7 * 60,
    val windDownMinutes: Int = 30,
    val morningLockMinutes: Int = 30,

    val challengeKind: ChallengeKind = ChallengeKind.PUSHUPS,
    val repsPerMinute: Int = 2,
    val maxUnlockMinutes: Int = 10,
    val dailyUnlockCap: Int = 3,

    val aiProvider: AiProvider = AiProvider.OPENROUTER,
    val aiBaseUrl: String = AiProvider.OPENROUTER.baseUrl,
    val aiModel: String = AiProvider.OPENROUTER.defaultModel,
    val aiApiKey: String = "",

    /** Last day whose morning summary was posted. */
    val lastSummaryEpochDay: Long = -1,
    /** Optional URL of a newer detection_rules.json (e.g. a raw GitHub file). */
    val rulesUrl: String = "",
    val lastRulesCheckMs: Long = 0,
    val lastRulesResult: String = "",
) {
    val planConfig get() = PlanConfig(baselineMinutes, taperWeeks, maxOptIn)
    val targets get() = Targets(manageReels, manageShorts, blockFeed, blockExplore)
    val sleep get() = SleepSchedule(sleepEnabled, bedMinute, wakeMinute, windDownMinutes, morningLockMinutes)
    val ai get() = AiConfig(aiProvider, aiBaseUrl, aiModel, aiApiKey)

    fun todayPolicy(): DayPolicy = when (mode) {
        PlanMode.TAPER -> PlanEngine.policyFor(planConfig, planStep)
        PlanMode.MANUAL -> PlanEngine.manualPolicy(manualAction, manualLimitMinutes, manualFrictionSeconds, blockFeed)
    }

    fun unlockActive(now: Long) = unlockUntilMs > now

    /**
     * Strict mode only lets you loosen settings in a 5-minute window that opens 10 minutes after you ask.
     * Tightening is always allowed.
     */
    fun canLoosen(now: Long): Boolean {
        if (!strictMode) return true
        val r = settingsUnlockRequestedAt
        return r > 0 && now >= r + STRICT_COOLDOWN_MS && now < r + STRICT_COOLDOWN_MS + STRICT_WINDOW_MS
    }

    companion object {
        const val STRICT_COOLDOWN_MS = 10 * 60_000L
        const val STRICT_WINDOW_MS = 5 * 60_000L
    }
}

private val Context.dataStore by preferencesDataStore(name = "settings")

/** Settings persisted with DataStore, one preference key per field. */
class SettingsStore(private val context: Context) {

    private object K {
        val onboarded = booleanPreferencesKey("onboarded")
        val mode = stringPreferencesKey("mode")
        val manageReels = booleanPreferencesKey("manageReels")
        val manageShorts = booleanPreferencesKey("manageShorts")
        val blockFeed = booleanPreferencesKey("blockFeed")
        val blockExplore = booleanPreferencesKey("blockExplore")
        val hideTabButtons = booleanPreferencesKey("hideTabButtons")
        val removeFeedShorts = booleanPreferencesKey("removeFeedShorts")
        val manualAction = stringPreferencesKey("manualAction")
        val manualLimitMinutes = intPreferencesKey("manualLimitMinutes")
        val manualFrictionSeconds = intPreferencesKey("manualFrictionSeconds")
        val baselineMinutes = intPreferencesKey("baselineMinutes")
        val taperWeeks = intPreferencesKey("taperWeeks")
        val planStartEpochDay = longPreferencesKey("planStartEpochDay")
        val planStep = intPreferencesKey("planStep")
        val advanceRegardless = booleanPreferencesKey("advanceRegardless")
        val maxOptIn = booleanPreferencesKey("maxOptIn")
        val lastRolloverEpochDay = longPreferencesKey("lastRolloverEpochDay")
        val streak = intPreferencesKey("streak")
        val bestStreak = intPreferencesKey("bestStreak")
        val strictMode = booleanPreferencesKey("strictMode")
        val settingsUnlockRequestedAt = longPreferencesKey("settingsUnlockRequestedAt")
        val unlockUntilMs = longPreferencesKey("unlockUntilMs")
        val unlockLabel = stringPreferencesKey("unlockLabel")
        val postModeMinutes = intPreferencesKey("postModeMinutes")
        val sleepEnabled = booleanPreferencesKey("sleepEnabled")
        val bedMinute = intPreferencesKey("bedMinute")
        val wakeMinute = intPreferencesKey("wakeMinute")
        val windDownMinutes = intPreferencesKey("windDownMinutes")
        val morningLockMinutes = intPreferencesKey("morningLockMinutes")
        val challengeKind = stringPreferencesKey("challengeKind")
        val repsPerMinute = intPreferencesKey("repsPerMinute")
        val maxUnlockMinutes = intPreferencesKey("maxUnlockMinutes")
        val dailyUnlockCap = intPreferencesKey("dailyUnlockCap")
        val aiProvider = stringPreferencesKey("aiProvider")
        val aiBaseUrl = stringPreferencesKey("aiBaseUrl")
        val aiModel = stringPreferencesKey("aiModel")
        val aiApiKey = stringPreferencesKey("aiApiKey")
        val lastSummaryEpochDay = longPreferencesKey("lastSummaryEpochDay")
        val rulesUrl = stringPreferencesKey("rulesUrl")
        val lastRulesCheckMs = longPreferencesKey("lastRulesCheckMs")
        val lastRulesResult = stringPreferencesKey("lastRulesResult")
    }

    val data: Flow<Settings> = context.dataStore.data.map { it.toSettings() }

    suspend fun update(transform: suspend (Settings) -> Settings) {
        context.dataStore.edit { prefs ->
            val next = transform(prefs.toSettings())
            prefs.write(next)
        }
    }

    private inline fun <reified E : Enum<E>> enumOr(v: String?, d: E): E =
        v?.let { s -> enumValues<E>().firstOrNull { it.name == s } } ?: d

    private fun Preferences.toSettings(): Settings {
        val d = Settings()
        return Settings(
            onboarded = this[K.onboarded] ?: d.onboarded,
            mode = enumOr(this[K.mode], d.mode),
            manageReels = this[K.manageReels] ?: d.manageReels,
            manageShorts = this[K.manageShorts] ?: d.manageShorts,
            blockFeed = this[K.blockFeed] ?: d.blockFeed,
            blockExplore = this[K.blockExplore] ?: d.blockExplore,
            hideTabButtons = this[K.hideTabButtons] ?: d.hideTabButtons,
            removeFeedShorts = this[K.removeFeedShorts] ?: d.removeFeedShorts,
            manualAction = enumOr(this[K.manualAction], d.manualAction),
            manualLimitMinutes = this[K.manualLimitMinutes] ?: d.manualLimitMinutes,
            manualFrictionSeconds = this[K.manualFrictionSeconds] ?: d.manualFrictionSeconds,
            baselineMinutes = this[K.baselineMinutes] ?: d.baselineMinutes,
            taperWeeks = this[K.taperWeeks] ?: d.taperWeeks,
            planStartEpochDay = this[K.planStartEpochDay] ?: d.planStartEpochDay,
            planStep = this[K.planStep] ?: d.planStep,
            advanceRegardless = this[K.advanceRegardless] ?: d.advanceRegardless,
            maxOptIn = this[K.maxOptIn] ?: d.maxOptIn,
            lastRolloverEpochDay = this[K.lastRolloverEpochDay] ?: d.lastRolloverEpochDay,
            streak = this[K.streak] ?: d.streak,
            bestStreak = this[K.bestStreak] ?: d.bestStreak,
            strictMode = this[K.strictMode] ?: d.strictMode,
            settingsUnlockRequestedAt = this[K.settingsUnlockRequestedAt] ?: d.settingsUnlockRequestedAt,
            unlockUntilMs = this[K.unlockUntilMs] ?: d.unlockUntilMs,
            unlockLabel = this[K.unlockLabel] ?: d.unlockLabel,
            postModeMinutes = this[K.postModeMinutes] ?: d.postModeMinutes,
            sleepEnabled = this[K.sleepEnabled] ?: d.sleepEnabled,
            bedMinute = this[K.bedMinute] ?: d.bedMinute,
            wakeMinute = this[K.wakeMinute] ?: d.wakeMinute,
            windDownMinutes = this[K.windDownMinutes] ?: d.windDownMinutes,
            morningLockMinutes = this[K.morningLockMinutes] ?: d.morningLockMinutes,
            challengeKind = enumOr(this[K.challengeKind], d.challengeKind),
            repsPerMinute = this[K.repsPerMinute] ?: d.repsPerMinute,
            maxUnlockMinutes = this[K.maxUnlockMinutes] ?: d.maxUnlockMinutes,
            dailyUnlockCap = this[K.dailyUnlockCap] ?: d.dailyUnlockCap,
            aiProvider = enumOr(this[K.aiProvider], d.aiProvider),
            aiBaseUrl = this[K.aiBaseUrl] ?: d.aiBaseUrl,
            aiModel = this[K.aiModel] ?: d.aiModel,
            aiApiKey = this[K.aiApiKey]?.let { KeyCipher.decrypt(it) } ?: d.aiApiKey,
            lastSummaryEpochDay = this[K.lastSummaryEpochDay] ?: d.lastSummaryEpochDay,
            rulesUrl = this[K.rulesUrl] ?: d.rulesUrl,
            lastRulesCheckMs = this[K.lastRulesCheckMs] ?: d.lastRulesCheckMs,
            lastRulesResult = this[K.lastRulesResult] ?: d.lastRulesResult,
        )
    }

    private fun androidx.datastore.preferences.core.MutablePreferences.write(s: Settings) {
        this[K.onboarded] = s.onboarded
        this[K.mode] = s.mode.name
        this[K.manageReels] = s.manageReels
        this[K.manageShorts] = s.manageShorts
        this[K.blockFeed] = s.blockFeed
        this[K.blockExplore] = s.blockExplore
        this[K.hideTabButtons] = s.hideTabButtons
        this[K.removeFeedShorts] = s.removeFeedShorts
        this[K.manualAction] = s.manualAction.name
        this[K.manualLimitMinutes] = s.manualLimitMinutes
        this[K.manualFrictionSeconds] = s.manualFrictionSeconds
        this[K.baselineMinutes] = s.baselineMinutes
        this[K.taperWeeks] = s.taperWeeks
        this[K.planStartEpochDay] = s.planStartEpochDay
        this[K.planStep] = s.planStep
        this[K.advanceRegardless] = s.advanceRegardless
        this[K.maxOptIn] = s.maxOptIn
        this[K.lastRolloverEpochDay] = s.lastRolloverEpochDay
        this[K.streak] = s.streak
        this[K.bestStreak] = s.bestStreak
        this[K.strictMode] = s.strictMode
        this[K.settingsUnlockRequestedAt] = s.settingsUnlockRequestedAt
        this[K.unlockUntilMs] = s.unlockUntilMs
        this[K.unlockLabel] = s.unlockLabel
        this[K.postModeMinutes] = s.postModeMinutes
        this[K.sleepEnabled] = s.sleepEnabled
        this[K.bedMinute] = s.bedMinute
        this[K.wakeMinute] = s.wakeMinute
        this[K.windDownMinutes] = s.windDownMinutes
        this[K.morningLockMinutes] = s.morningLockMinutes
        this[K.challengeKind] = s.challengeKind.name
        this[K.repsPerMinute] = s.repsPerMinute
        this[K.maxUnlockMinutes] = s.maxUnlockMinutes
        this[K.dailyUnlockCap] = s.dailyUnlockCap
        this[K.aiProvider] = s.aiProvider.name
        this[K.aiBaseUrl] = s.aiBaseUrl
        this[K.aiModel] = s.aiModel
        // The API key is encrypted with a key held in the Android Keystore.
        this[K.aiApiKey] = KeyCipher.encrypt(s.aiApiKey)
        this[K.lastSummaryEpochDay] = s.lastSummaryEpochDay
        this[K.rulesUrl] = s.rulesUrl
        this[K.lastRulesCheckMs] = s.lastRulesCheckMs
        this[K.lastRulesResult] = s.lastRulesResult
    }
}

fun ChallengeKind.exercise(): Exercise = when (this) {
    ChallengeKind.PUSHUPS -> Exercise.PUSHUPS
    ChallengeKind.SQUATS -> Exercise.SQUATS
}
