package com.reelblocker.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import com.reelblocker.BuildConfig
import com.reelblocker.challenge.ChallengeActivity
import com.reelblocker.data.AppGraph
import com.reelblocker.data.Settings
import com.reelblocker.detect.Detection
import com.reelblocker.detect.DetectionRules
import com.reelblocker.detect.Detector
import com.reelblocker.detect.ScreenType
import com.reelblocker.detect.UiNode
import com.reelblocker.enforce.Overlays
import com.reelblocker.policy.BlockReason
import com.reelblocker.policy.Decision
import com.reelblocker.policy.PolicyEngine
import com.reelblocker.policy.PolicyInput
import com.reelblocker.track.UsageTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

private const val TAG = "ReelBlocker"

class AccessibilityUiNode(private val n: AccessibilityNodeInfo) : UiNode {
    override val viewId: String? get() = n.viewIdResourceName
    override val contentDesc: String? get() = n.contentDescription?.toString()
    override val text: String? get() = n.text?.toString()
    override val isSelected: Boolean get() = n.isSelected
    override val visibleHeight: Int
        get() = if (!n.isVisibleToUser) 0 else android.graphics.Rect().also { n.getBoundsInScreen(it) }.height().coerceAtLeast(0)
    override val childCount: Int get() = n.childCount
    override fun child(i: Int): UiNode? = n.getChild(i)?.let { AccessibilityUiNode(it) }
}

/**
 * Watches Instagram and YouTube, classifies the current screen, asks the policy engine what to do
 * and enforces it with BACK/HOME actions and overlays.
 */
class ReelBlockerService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val main = Handler(Looper.getMainLooper())
    private lateinit var detector: Detector
    private lateinit var overlays: Overlays
    private lateinit var tracker: UsageTracker
    private var ticker: Job? = null

    private var last: Detection? = null

    // State of the current short-form session.
    private var shortFormSince = 0L
    private var lastShortFormSeen = 0L
    /** True unless this short-form session started from something sent to you (see onDetection). */
    private var enteredViaTab = false
    private var lastDmSeenAt = 0L
    private var pagerIndex: Int? = null
    private var scrolledPastFirst = false
    private var frictionPassed = false
    private var lastNudgeAtSeconds = 0L
    private var lastBackAt = 0L
    private var backsInARow = 0
    private var mutedForFriction = false

    @Volatile var lastDump: String = ""
        private set

    private val settings: Settings get() = AppGraph.settings.value

    private val evalRunnable = Runnable { evaluate() }

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            scope.launch { tracker.onScreen(ScreenType.OUTSIDE, System.currentTimeMillis()) }
            last = null
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        detector = Detector(DetectionRules.parse(com.reelblocker.detect.RulesStore.load(this)))
        com.reelblocker.system.Notifier.clearServiceOff(this)
        overlays = Overlays(this)
        tracker = UsageTracker(AppGraph.db.stats())
        AppGraph.service = this
        // The system may reconnect the same instance (e.g. after UiAutomation runs); don't double up.
        ticker?.cancel()
        runCatching { unregisterReceiver(screenOff) }
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        scope.launch {
            tracker.load()
            AppGraph.ensureRolledOver()
        }
        ticker = scope.launch {
            var n = 0
            while (isActive) {
                delay(5_000)
                if (last?.type != null && last?.type != ScreenType.OUTSIDE) evaluate()
                if (++n % 12 == 0) AppGraph.ensureRolledOver()
            }
        }
        debug("service connected")
        if (BuildConfig.DEBUG) {
            runCatching { unregisterReceiver(debugDump) }
            ContextCompat.registerReceiver(this, debugDump, IntentFilter(ACTION_DEBUG_DUMP), ContextCompat.RECEIVER_EXPORTED)
        }
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        val pkg = e.packageName?.toString() ?: return
        if (detector.isTarget(pkg)) {
            if (e.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED && last?.type?.isShortForm == true) {
                onShortFormScroll(e)
            }
            scheduleEval(if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) 50 else 150)
            scheduleCovers()
        } else if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (pkg in GUARDED_PACKAGES && settings.strictMode) guardSettings(pkg)
            if (pkg != packageName) scheduleEval(150)
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        AppGraph.service = null
        runCatching { unregisterReceiver(screenOff) }
        runCatching { unregisterReceiver(debugDump) }
        restoreAudio()
        tracking = false
        main.removeCallbacksAndMessages(null)
        // The system can stop the service before onServiceConnected ever ran.
        if (::overlays.isInitialized) overlays.hideAll()
        scope.cancel()
        super.onDestroy()
    }

    private var evalPendingSince = 0L

    /** Debounced, but never postponed for more than 400 ms, so constant scrolling can't starve it. */
    private fun scheduleEval(delayMs: Long) {
        val now = System.currentTimeMillis()
        if (evalPendingSince == 0L) evalPendingSince = now
        if (now - evalPendingSince >= 400) return // already due soon; let it run
        main.removeCallbacks(evalRunnable)
        main.postDelayed(evalRunnable, delayMs.coerceAtMost(400 - (now - evalPendingSince)))
    }

    // ---- tab covers track the bar on their own fast path ----
    private var lastCoverAt = 0L
    private var coverPending = false
    private val coverRunnable = Runnable { coverPending = false; refreshCovers() }
    private val coverSettleRunnable = Runnable { refreshCovers() }

    /**
     * Throttled (not debounced): while YouTube/Instagram scroll and the nav bar moves, covers are
     * repositioned at most every 40 ms, plus once more after things settle.
     */
    private fun scheduleCovers() {
        val now = System.currentTimeMillis()
        val wait = 40 - (now - lastCoverAt)
        if (wait <= 0) {
            main.removeCallbacks(coverRunnable); coverPending = false
            refreshCovers()
        } else if (!coverPending) {
            coverPending = true
            main.postDelayed(coverRunnable, wait)
        }
        main.removeCallbacks(coverSettleRunnable)
        main.postDelayed(coverSettleRunnable, 300)
    }

    private fun refreshCovers() {
        lastCoverAt = System.currentTimeMillis()
        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: return
        if (!detector.isTarget(pkg)) { stopCoverTracking(); return }
        updateTabCovers(root, Detection(pkg, last?.takeIf { it.pkg == pkg }?.type ?: ScreenType.OTHER_IN_APP))
    }

    /** A reel pager reports its item index; moving off the first item means "scrolled to the next one". */
    private fun onShortFormScroll(e: AccessibilityEvent) {
        val idx = e.fromIndex
        if (idx >= 0) {
            val first = pagerIndex
            if (first == null) pagerIndex = idx else if (idx != first) scrolledPastFirst = true
        } else if (Build.VERSION.SDK_INT >= 28 && e.scrollDeltaY != 0) {
            scrolledPastFirst = true
        }
    }

    private fun evaluate() {
        evalPendingSince = 0L
        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: return
        if (pkg == packageName) { stopCoverTracking(); return } // our own app and overlays
        val det = if (detector.isTarget(pkg)) detector.classify(pkg, AccessibilityUiNode(root), realScreen().height())
        else Detection(pkg, ScreenType.OUTSIDE)
        if (det.type == ScreenType.OUTSIDE) stopCoverTracking() else updateTabCovers(root, det)
        if (det.pkg == YOUTUBE && det.type == ScreenType.OTHER_IN_APP) removeFeedShorts(root)
        onDetection(det)
    }

    private fun onDetection(det: Detection) {
        val now = System.currentTimeMillis()
        val prev = last
        last = det
        if (prev?.type != det.type) debug("screen ${det.type} pkg=${det.pkg} viaTab=${det.viaTab} matched=${det.matched}")

        if (det.inDm) lastDmSeenAt = now
        if (det.type.isShortForm) {
            val fresh = prev?.type?.isShortForm != true && now - lastShortFormSeen > 3_000
            if (fresh) {
                shortFormSince = now
                // Only a reel someone sent you gets the one free play: opened from an Instagram DM, or from a
                // link in another app. Reels opened from the feed, Explore or a profile count as browsing.
                val fromDm = det.pkg == "com.instagram.android" && now - lastDmSeenAt < 5_000
                val fromOtherApp = prev == null || prev.type == ScreenType.OUTSIDE || prev.pkg != det.pkg
                enteredViaTab = det.viaTab || !(fromDm || fromOtherApp)
                pagerIndex = null
                scrolledPastFirst = false
            } else if (det.viaTab) {
                enteredViaTab = true
            }
            lastShortFormSeen = now
        } else {
            if (now - lastShortFormSeen > 30_000) frictionPassed = false
            if (prev?.type?.isShortForm == true) restoreAudio()
        }

        scope.launch {
            if (tracker.onScreen(det.type, now)) {
                lastNudgeAtSeconds = 0
                AppGraph.ensureRolledOver()
            }
            val s = settings
            val decision = PolicyEngine.decide(
                PolicyInput(
                    screen = det.type,
                    enteredViaTab = enteredViaTab,
                    scrolledPastFirst = scrolledPastFirst,
                    policy = s.todayPolicy(),
                    targets = s.targets,
                    shortFormSecondsToday = tracker.shortFormSecondsToday,
                    lastNudgeAtSeconds = lastNudgeAtSeconds,
                    unlockActive = s.unlockActive(now),
                    inSleepWindow = s.sleep.isLocked(AppGraph.minuteOfDay()),
                    frictionPassed = frictionPassed,
                )
            )
            enforce(decision, det)
        }
    }

    private fun enforce(d: Decision, det: Detection) {
        if (d != Decision.Allow) debug("decision $d on ${det.type}")
        when (d) {
            Decision.Allow -> {
                backsInARow = 0
                if (overlays.fullKind == "friction" && !det.type.isShortForm) { overlays.hideFull(); restoreAudio() }
            }
            is Decision.Nudge -> {
                lastNudgeAtSeconds = tracker.shortFormSecondsToday
                val msg = if (d.budgetMinutes != null)
                    "${d.minutesToday} of ${d.budgetMinutes} min used today"
                else "${d.minutesToday} min of Reels & Shorts today"
                overlays.showNudge(msg)
                count(nudges = 1)
            }
            is Decision.Friction -> {
                if (overlays.fullKind != "friction") {
                    muteAudio()
                    count(frictions = 1)
                    overlays.showFriction(d.seconds,
                        onContinue = { frictionPassed = true; restoreAudio() },
                        onLeave = { restoreAudio(); performGlobalAction(GLOBAL_ACTION_BACK) })
                }
            }
            is Decision.Block -> block(d.reason)
            is Decision.BlockApp -> {
                performGlobalAction(GLOBAL_ACTION_HOME)
                if (overlays.fullKind != "sleep") {
                    count(blocks = 1)
                    val s = settings.sleep
                    overlays.showSleep("Instagram and YouTube open again at ${fmt(s.lockEnd())}.") {}
                }
            }
        }
    }

    private fun block(reason: BlockReason, det: Detection? = last) {
        val now = System.currentTimeMillis()
        if (now - lastBackAt < 700) return
        lastBackAt = now
        backsInARow++
        // On the Reels/Shorts tab, Back doesn't leave the tab (it exits the app), so tap the app's
        // Home tab instead. For a reel opened from a DM, Back returns to the chat.
        val escaped = backsInARow <= 3 && (det?.viaTab == true || backsInARow > 1) && det != null && tapEscapeTab(det.pkg)
        // If repeated attempts haven't got us off the screen, go to the launcher rather than loop.
        if (!escaped) performGlobalAction(if (backsInARow > 3) GLOBAL_ACTION_HOME else GLOBAL_ACTION_BACK)
        debug("block $reason escapedViaTab=$escaped backsInARow=$backsInARow")
        if (overlays.fullKind == "block") return
        count(blocks = 1)
        val s = settings
        val (title, msg) = when (reason) {
            BlockReason.BUDGET_EXHAUSTED -> "Today's ${s.todayPolicy().budgetMinutes} minutes are used up" to
                "Reels & Shorts are blocked until tomorrow."
            BlockReason.SINGLE_REEL_SCROLL -> "Only the reel you were sent" to "Scrolling on is blocked."
            BlockReason.FEED_BLOCKED -> "Feed is blocked" to "DMs, Stories and search still work."
            BlockReason.EXPLORE_BLOCKED -> "Explore is blocked" to "DMs, Stories and profiles still work."
            else -> "Reels & Shorts are blocked" to "Earn a few minutes with a challenge."
        }
        val earn = "Earn ${s.maxUnlockMinutes} min · ${s.maxUnlockMinutes * s.repsPerMinute} ${s.challengeKind.title.lowercase()}"
        scope.launch {
            val left = (s.dailyUnlockCap - AppGraph.unlocksUsedToday()).coerceAtLeast(0)
            overlays.showBlock(
                title, msg, onOk = {},
                earnLabel = if (left > 0) earn else null, onEarn = { openChallenge() },
                footer = if (left > 0) "$left of ${s.dailyUnlockCap} unlocks left today" else "No unlocks left today",
            )
        }
    }

    /** Is short-form fully off-limits right now (full block, or today's budget used up)? */
    private fun shortFormBlockedNow(pkg: String): Boolean {
        val s = settings
        val now = System.currentTimeMillis()
        if (s.unlockActive(now)) return false
        val managed = when (pkg) {
            "com.instagram.android" -> s.manageReels
            "com.google.android.youtube" -> s.manageShorts
            else -> false
        }
        if (!managed) return false
        val budget = s.todayPolicy().budgetMinutes ?: return false
        return budget == 0 || tracker.shortFormSecondsToday >= budget * 60L
    }

    /** Covers the Reels/Shorts tab buttons with a patch in the nav bar's colour while they're blocked. */
    private fun updateTabCovers(root: AccessibilityNodeInfo, det: Detection) {
        val ref = detector.rules.hideTabs[det.pkg]
        if (ref == null || !settings.hideTabButtons || det.type == ScreenType.OUTSIDE || !shortFormBlockedNow(det.pkg)) {
            stopCoverTracking(); return
        }
        val screen = realScreen()
        val found = ArrayList<AccessibilityNodeInfo>()
        fun consider(n: AccessibilityNodeInfo) {
            if (!n.isVisibleToUser) return
            val r = Rect().also { n.getBoundsInScreen(it) }
            // Only ever cover something shaped like a bottom-nav button in the bottom 20% of the screen.
            // Other nodes can share the label (e.g. a "Reels" page or section), and covering those hides the app.
            if (isNavButton(r, screen.width(), screen.height()) && r.top >= screen.height() * 4 / 5) found += n
        }
        ref.ids.forEach { id -> root.findAccessibilityNodeInfosByViewId("${det.pkg}:id/$id").forEach(::consider) }
        if (found.isEmpty()) ref.descs.forEach { d -> findByLabel(root, d).forEach(::consider) }
        if (found.isEmpty()) {
            // Bar not on screen right now (e.g. YouTube hid it while scrolling). Keep tracking the nodes we have.
            if (trackedNodes.isEmpty()) overlays.hideCovers()
            return
        }
        trackedNodes = found
        trackedPkg = det.pkg
        coverColor = colorFor(det.pkg)
        placeTrackedCovers()
        if (!tracking) { tracking = true; main.post(coverTick) }
    }

    // ---- frame-rate tracking: nav bars slide in and out without sending accessibility events ----
    private var trackedNodes: List<AccessibilityNodeInfo> = emptyList()
    private var trackedPkg: String? = null
    private var coverColor = Color.BLACK
    private var tracking = false
    private var lostTicks = 0

    private val coverTick = object : Runnable {
        override fun run() {
            if (!tracking) return
            if (!placeTrackedCovers()) {
                // Node went stale (view recycled / screen changed): search again, at most every ~200 ms.
                if (++lostTicks % 6 == 0) refreshCovers()
            } else lostTicks = 0
            if (tracking) main.postDelayed(this, 32)
        }
    }

    /** The full physical screen, including the gesture/nav-bar area (displayMetrics leaves that out on some phones). */
    private fun realScreen(): Rect =
        if (Build.VERSION.SDK_INT >= 30) Rect(getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds)
        else android.util.DisplayMetrics().also {
            @Suppress("DEPRECATION") getSystemService(android.view.WindowManager::class.java).defaultDisplay.getRealMetrics(it)
        }.let { Rect(0, 0, it.widthPixels, it.heightPixels) }

    private fun isNavButton(r: Rect, w: Int, h: Int) =
        r.width() in 1..(w * 2 / 5) && r.height() in 1..(h / 8)

    /**
     * Re-reads each tracked node's live position and moves the covers with it, clipped to the screen.
     * Returns false if a node is gone and needs a fresh search.
     */
    private fun placeTrackedCovers(): Boolean {
        val screen = realScreen()
        val rects = ArrayList<Rect>()
        var alive = true
        for (n in trackedNodes) {
            if (!n.refresh()) { alive = false; continue }
            if (!n.isVisibleToUser) continue
            val r = Rect().also { n.getBoundsInScreen(it) }
            if (!isNavButton(r, screen.width(), screen.height())) continue
            // Sliding bar: cover only the part still on screen, and only near the bottom.
            if (!r.intersect(screen) || r.height() < 2 || r.top < screen.height() * 3 / 5) continue
            rects += r
        }
        if (rects.isEmpty()) overlays.hideCovers() else overlays.showCovers(rects, coverColor)
        return alive && trackedNodes.isNotEmpty()
    }

    private fun stopCoverTracking() {
        tracking = false
        trackedNodes = emptyList()
        trackedPkg = null
        main.removeCallbacks(coverTick)
        overlays.hideCovers()
    }

    private fun colorFor(pkg: String): Int {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val key = "$pkg:$night"
        val cached = navColorCache[key]
        val now = System.currentTimeMillis()
        if ((cached == null || now - cached.second > 5 * 60_000) && trackedNodes.isNotEmpty()) {
            val r = Rect().also { trackedNodes.first().getBoundsInScreen(it) }
            sampleNavColor(key, r)
        }
        return cached?.first ?: when {
            !night -> Color.WHITE
            pkg == "com.google.android.youtube" -> Color.parseColor("#0F0F0F")
            else -> Color.parseColor("#0C1014") // Instagram dark nav bar
        }
    }

    /** pkg:night -> (nav bar colour, when sampled). */
    private val navColorCache = HashMap<String, Pair<Int, Long>>()
    private var sampling = false

    /**
     * Android 11+: screenshot the display and read the nav bar's colour just beside the covered button
     * (outside the cover itself), so the patch matches in any theme.
     */
    private fun sampleNavColor(key: String, r: Rect) {
        if (Build.VERSION.SDK_INT < 30 || sampling) return
        sampling = true
        // Sample just outside all four corners of the button and take the most common colour: one side can
        // land on a highlighted neighbour (e.g. Instagram's selected-Home pill), the bar background wins the vote.
        val points = listOf(r.left - 3 to r.top + 3, r.right + 3 to r.top + 3, r.left - 3 to r.bottom - 3, r.right + 3 to r.bottom - 3)
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                runCatching {
                    val hb = result.hardwareBuffer
                    val bmp = Bitmap.wrapHardwareBuffer(hb, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                    hb.close()
                    if (bmp != null) {
                        val c = points
                            .map { (px, py) -> bmp.getPixel(px.coerceIn(0, bmp.width - 1), py.coerceIn(0, bmp.height - 1)) or 0xFF000000.toInt() }
                            .groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
                        bmp.recycle()
                        navColorCache[key] = c to System.currentTimeMillis()
                        if (key.startsWith("$trackedPkg:")) coverColor = c
                        overlays.recolorCovers(c)
                        debug("nav colour for $key = #%06X".format(c and 0xFFFFFF))
                    }
                }
                sampling = false
            }
            override fun onFailure(errorCode: Int) {
                debug("screenshot failed: $errorCode")
                sampling = false
            }
        })
    }

    // ---- removing Shorts tiles from YouTube's feed, using YouTube's own "Show fewer Shorts" ----
    private var feedMenuOpenedAt = 0L
    private var feedNextTryAt = 0L
    private var feedRemoved = 0

    /**
     * Two steps, one per evaluation: open the ⋮ menu of a visible "… - play Short" tile, then press
     * "Show fewer Shorts" in it. Anything unexpected closes the menu and backs off; it never presses
     * any other menu item and never touches long-form videos (theirs are labelled "Action menu for …").
     */
    private fun removeFeedShorts(root: AccessibilityNodeInfo) {
        if (!settings.removeFeedShorts || !settings.manageShorts || settings.unlockActive(System.currentTimeMillis())) return
        val now = System.currentTimeMillis()

        if (feedMenuOpenedAt > 0) {
            val item = root.findAccessibilityNodeInfosByText(FEWER_SHORTS)
                .firstOrNull { it.text?.toString()?.trim().equals(FEWER_SHORTS, ignoreCase = true) && it.isVisibleToUser }
            when {
                item != null -> {
                    clickNodeOrParent(item)
                    feedMenuOpenedAt = 0
                    feedNextTryAt = now + 800
                    feedRemoved++
                    debug("feed Short removed (#$feedRemoved)")
                }
                now - feedMenuOpenedAt > 2500 -> {
                    // The menu that opened isn't the one we expected: close it and leave the feed alone for a while.
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    feedMenuOpenedAt = 0
                    feedNextTryAt = now + 30_000
                    debug("feed Short menu had no '$FEWER_SHORTS'; backing off")
                }
            }
            return
        }
        if (now < feedNextTryAt) return

        val screenH = realScreen().height()
        val tile = root.findAccessibilityNodeInfosByText(PLAY_SHORT).firstOrNull { n ->
            val d = n.contentDescription?.toString() ?: return@firstOrNull false
            if (!d.trim().endsWith(PLAY_SHORT, ignoreCase = true) || !n.isVisibleToUser) return@firstOrNull false
            val r = Rect().also { n.getBoundsInScreen(it) }
            // Fully on screen and above the bottom bar, so the menu we open is the one we mean.
            r.top >= 0 && r.bottom <= screenH * 85 / 100 && r.height() > 0
        } ?: return
        val menu = findDescendant(tile) { it.contentDescription?.toString() == MORE_ACTIONS } ?: return
        if (clickNodeOrParent(menu)) {
            feedMenuOpenedAt = now
            scheduleEval(350) // look for the menu item shortly
        } else {
            feedNextTryAt = now + 5_000
        }
    }

    private fun findDescendant(root: AccessibilityNodeInfo, max: Int = 200, pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val q = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var seen = 0
        while (q.isNotEmpty() && seen++ < max) {
            val n = q.removeFirst()
            if (pred(n)) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { q.add(it) }
        }
        return null
    }

    private fun clickNodeOrParent(n: AccessibilityNodeInfo?): Boolean {
        var cur = n
        repeat(4) {
            val c = cur ?: return false
            if (c.isClickable) return c.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            cur = c.parent
        }
        return false
    }

    /** Clicks the target app's Home tab (from the "escape" rules), or its clickable parent. */
    private fun tapEscapeTab(pkg: String): Boolean {
        val esc = detector.rules.escape[pkg] ?: return false
        val root = rootInActiveWindow ?: return false
        fun clickUp(n: AccessibilityNodeInfo?): Boolean {
            var cur = n
            repeat(4) {
                val c = cur ?: return false
                if (c.isClickable) return c.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                cur = c.parent
            }
            return false
        }
        for (id in esc.ids) {
            root.findAccessibilityNodeInfosByViewId("$pkg:id/$id").firstOrNull()?.let { if (clickUp(it)) return true }
        }
        val screenH = realScreen().height()
        for (d in esc.descs) {
            // Only bottom-bar buttons: other nodes may share the "Home" label.
            val tab = findByLabel(root, d).firstOrNull { n ->
                val r = Rect().also { n.getBoundsInScreen(it) }
                n.isVisibleToUser && r.top >= screenH * 4 / 5
            }
            if (clickUp(tab)) return true
        }
        return false
    }

    /**
     * Nodes whose content description or text is exactly [label] (case-insensitive). Uses the system's
     * indexed search, which finds the bottom bar even under a huge feed where a manual walk would give up.
     */
    private fun findByLabel(root: AccessibilityNodeInfo, label: String): List<AccessibilityNodeInfo> =
        root.findAccessibilityNodeInfosByText(label).filter { n ->
            n.contentDescription?.toString()?.trim()?.equals(label, ignoreCase = true) == true ||
                n.text?.toString()?.trim()?.equals(label, ignoreCase = true) == true
        }

    private fun openChallenge() {
        startActivity(Intent(this, ChallengeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Strict mode: back out of the screens that would switch the service off or uninstall the app. */
    private fun guardSettings(pkg: String) {
        val s = settings
        if (s.canLoosen(System.currentTimeMillis())) return
        val root = rootInActiveWindow ?: return
        val snap = Detector.snapshot(AccessibilityUiNode(root), maxNodes = 600)
        val mentionsUs = snap.texts.any { it.contains(APP_LABEL, ignoreCase = true) }
        if (!mentionsUs) return
        val risky = pkg != "com.android.settings" || snap.texts.any { t ->
            RISKY_WORDS.any { t.contains(it, ignoreCase = true) }
        }
        if (risky) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            overlays.showNudge("Strict mode is on. Ask for a settings unlock in ReelBlocker first.")
        }
    }

    private fun muteAudio() {
        val am = getSystemService(AudioManager::class.java)
        if (!mutedForFriction) {
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0) }
            mutedForFriction = true
        }
    }

    private fun restoreAudio() {
        if (!mutedForFriction) return
        val am = getSystemService(AudioManager::class.java)
        runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) }
        mutedForFriction = false
    }

    private fun count(blocks: Int = 0, nudges: Int = 0, frictions: Int = 0) {
        scope.launch(Dispatchers.IO) {
            AppGraph.db.stats().addCountsSafe(AppGraph.today(), blocks = blocks, nudges = nudges, frictions = frictions)
        }
    }

    private fun fmt(minuteOfDay: Int) = "%d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)

    // ---- developer tools ----

    /** Debug builds: logcat plus files/debug.log (some phones, e.g. vivo, hide app logcat output). */
    private fun debug(msg: String) {
        Log.d(TAG, msg)
        if (!BuildConfig.DEBUG) return
        runCatching {
            val f = File(filesDir, "debug.log")
            if (f.length() > 512_000) f.delete()
            f.appendText("${java.time.LocalTime.now().withNano(0)} $msg\n")
        }
    }

    /**
     * Debug builds: `adb shell am broadcast -a com.reelblocker.DEBUG_DUMP -p com.reelblocker [--ez text true]`
     * writes the current screen's tree to files/last_dump.txt. View ids only unless text is asked for.
     */
    private val debugDump = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            val withText = i?.getBooleanExtra("text", false) == true
            val root = rootInActiveWindow ?: return
            val pkg = root.packageName?.toString() ?: "?"
            val det = if (detector.isTarget(pkg)) detector.classify(pkg, AccessibilityUiNode(root), realScreen().height()) else Detection(pkg, ScreenType.OUTSIDE)
            val text = "package=$pkg\ndetected=${det.type} viaTab=${det.viaTab} matched=${det.matched}\n\n" +
                Detector.dump(AccessibilityUiNode(root), includeText = withText)
            runCatching { File(filesDir, "last_dump.txt").writeText(text) }
            debug("dump written: ${det.type}")
        }
    }

    /** Waits [delayMs] so you can switch to Instagram/YouTube, then dumps that screen's node tree. */
    fun captureDump(delayMs: Long, onDone: (String) -> Unit) {
        main.postDelayed({
            val root = rootInActiveWindow
            val text = if (root == null) "No active window." else {
                val pkg = root.packageName?.toString() ?: "?"
                val det = if (detector.isTarget(pkg)) detector.classify(pkg, AccessibilityUiNode(root), realScreen().height()) else Detection(pkg, ScreenType.OUTSIDE)
                "package=$pkg\ndetected=${det.type} viaTab=${det.viaTab} matched=${det.matched}\n\n" +
                    Detector.dump(AccessibilityUiNode(root))
            }
            lastDump = text
            Log.i(TAG, "DUMP\n$text")
            runCatching { File(filesDir, "last_dump.txt").writeText(text) }
            onDone(text)
        }, delayMs)
    }

    fun previewBlock() = block(BlockReason.FULL_BLOCK)

    /** Swap in newly downloaded detection rules without restarting. */
    fun reloadRules() = main.post {
        runCatching { detector = Detector(DetectionRules.parse(com.reelblocker.detect.RulesStore.load(this))) }
            .onSuccess { debug("rules reloaded: v${com.reelblocker.detect.RulesStore.currentVersion(this)}") }
    }

    companion object {
        const val APP_LABEL = "ReelBlocker"
        const val YOUTUBE = "com.google.android.youtube"
        const val PLAY_SHORT = "play Short"
        const val MORE_ACTIONS = "More actions"
        const val FEWER_SHORTS = "Show fewer Shorts"
        const val ACTION_DEBUG_DUMP = "com.reelblocker.DEBUG_DUMP"
        val GUARDED_PACKAGES = setOf(
            "com.android.settings",
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.accessibility",
        )
        private val RISKY_WORDS = listOf("uninstall", "force stop", "use reelblocker", "turn off", "stop", "disable")
    }
}
