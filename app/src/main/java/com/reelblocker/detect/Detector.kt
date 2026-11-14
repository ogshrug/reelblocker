package com.reelblocker.detect

import org.json.JSONArray
import org.json.JSONObject

/** What the user is looking at right now. */
enum class ScreenType {
    REELS, SHORTS, IG_FEED, IG_EXPLORE,
    /** Inside Instagram or YouTube, on a screen we never block (DMs, Stories, search, long-form video). */
    OTHER_IN_APP,
    /** Not in a target app at all. */
    OUTSIDE;

    val isShortForm get() = this == REELS || this == SHORTS
}

/** Minimal view of an accessibility node, so detection can be unit tested with fake trees. */
interface UiNode {
    val viewId: String?
    val contentDesc: String?
    val text: String?
    val isSelected: Boolean
    /** On-screen height in px, or 0 if the node isn't visible to the user. */
    val visibleHeight: Int
    val childCount: Int
    fun child(i: Int): UiNode?
}

data class ScreenRule(
    val type: ScreenType,
    val pkg: String,
    /** Matches when any of these view ids is on screen. */
    val anyIds: List<String> = emptyList(),
    /** Matches when a bottom-nav tab with one of these ids is selected. */
    val tabSelectedIds: List<String> = emptyList(),
    /** Matches when a selected node's content description equals one of these (lowercase). */
    val tabSelectedDescs: List<String> = emptyList(),
    /** Never matches while any of these ids is on screen. */
    val noneIds: List<String> = emptyList(),
    /**
     * An anyIds match only counts if that node is visible and at least this fraction of the screen tall.
     * YouTube reuses Shorts ids for the home-feed shelf and keeps a hidden player around; the real player is full-screen.
     */
    val minHeightFraction: Double = 0.0,
)

/** Nodes found by view id or by (lowercase) content description. */
data class NodeRef(val ids: List<String> = emptyList(), val descs: List<String> = emptyList())

data class DetectionRules(
    val targetPackages: Set<String>,
    val rules: List<ScreenRule>,
    /** Per package: the Home tab to tap when leaving a blocked tab. */
    val escape: Map<String, NodeRef> = emptyMap(),
    /** Per package: the Reels/Shorts tab buttons to cover while short-form is blocked. */
    val hideTabs: Map<String, NodeRef> = emptyMap(),
) {
    companion object {
        fun parse(json: String): DetectionRules {
            val root = JSONObject(json)
            val pkgs = root.getJSONArray("targetPackages").strings().toSet()
            val rules = root.getJSONArray("rules").let { arr ->
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    ScreenRule(
                        type = ScreenType.valueOf(o.getString("type")),
                        pkg = o.getString("package"),
                        anyIds = o.optJSONArray("anyIds").strings(),
                        tabSelectedIds = o.optJSONArray("tabSelectedIds").strings(),
                        tabSelectedDescs = o.optJSONArray("tabSelectedDescs").strings().map { it.lowercase() },
                        noneIds = o.optJSONArray("noneIds").strings(),
                        minHeightFraction = o.optDouble("minHeightFraction", 0.0),
                    )
                }
            }
            return DetectionRules(pkgs, rules, root.optJSONObject("escape").refs(), root.optJSONObject("hideTabs").refs())
        }

        private fun JSONObject?.refs(): Map<String, NodeRef> {
            if (this == null) return emptyMap()
            return keys().asSequence().associateWith { k ->
                val o = getJSONObject(k)
                NodeRef(o.optJSONArray("ids").strings(), o.optJSONArray("descs").strings().map { it.lowercase() })
            }
        }

        private fun JSONArray?.strings(): List<String> =
            if (this == null) emptyList() else (0 until length()).map { getString(it) }
    }
}

data class Detection(
    val pkg: String,
    val type: ScreenType,
    /** True when the match came from the bottom-nav tab (user chose the feed), not a shared link. */
    val viaTab: Boolean = false,
    val matched: String? = null,
    /** An Instagram DM thread is on screen (a reel opened from here counts as "sent to you"). */
    val inDm: Boolean = false,
)

/** Everything detection needs from one pass over the tree. */
data class TreeSnapshot(
    val ids: Set<String>,
    /** Tallest visible height seen for each id. */
    val idHeights: Map<String, Int> = emptyMap(),
    val selectedIds: Set<String>,
    val selectedDescs: Set<String>,
    val texts: List<String>,
)

class Detector(val rules: DetectionRules) {

    fun isTarget(pkg: String?) = pkg != null && pkg in rules.targetPackages

    /** [screenHeight] 0 skips height checks (unit tests without real bounds). */
    fun classify(pkg: String, root: UiNode, screenHeight: Int = 0): Detection {
        if (!isTarget(pkg)) return Detection(pkg, ScreenType.OUTSIDE)
        return classify(pkg, snapshot(root), screenHeight)
    }

    fun classify(pkg: String, snap: TreeSnapshot, screenHeight: Int = 0): Detection {
        val inDm = DM_IDS.any { (snap.idHeights[it] ?: 0) > 0 }
        return classifyScreen(pkg, snap, screenHeight).copy(inDm = inDm)
    }

    private fun classifyScreen(pkg: String, snap: TreeSnapshot, screenHeight: Int): Detection {
        for (rule in rules.rules) {
            if (rule.pkg != pkg) continue
            if (rule.noneIds.any { it in snap.ids }) continue
            rule.tabSelectedIds.firstOrNull { it in snap.selectedIds }?.let {
                return Detection(pkg, rule.type, viaTab = true, matched = "tab:$it")
            }
            rule.tabSelectedDescs.firstOrNull { it in snap.selectedDescs }?.let {
                return Detection(pkg, rule.type, viaTab = true, matched = "tabdesc:$it")
            }
            rule.anyIds.firstOrNull { id ->
                val h = snap.idHeights[id] ?: return@firstOrNull false
                h > 0 && (rule.minHeightFraction <= 0.0 || screenHeight <= 0 || h >= screenHeight * rule.minHeightFraction)
            }?.let {
                return Detection(pkg, rule.type, viaTab = false, matched = "id:$it")
            }
        }
        return Detection(pkg, ScreenType.OTHER_IN_APP)
    }

    companion object {
        /** Ids of an open Instagram DM thread. */
        val DM_IDS = listOf("thread_view_root", "message_thread_container", "direct_thread_header", "row_thread_composer_edittext")

        /** Breadth-first walk, capped so a huge tree can't stall the service. */
        fun snapshot(root: UiNode, maxNodes: Int = 1500): TreeSnapshot {
            val ids = HashSet<String>()
            val heights = HashMap<String, Int>()
            val selIds = HashSet<String>()
            val selDescs = HashSet<String>()
            val texts = ArrayList<String>()
            val queue = ArrayDeque<UiNode>()
            queue.add(root)
            var seen = 0
            while (queue.isNotEmpty() && seen < maxNodes) {
                val n = queue.removeFirst()
                seen++
                val id = n.viewId?.substringAfter(":id/")
                if (id != null) {
                    ids += id
                    val h = n.visibleHeight
                    if (h > (heights[id] ?: 0)) heights[id] = h else heights.putIfAbsent(id, 0)
                }
                // Off-screen pages (Instagram's swipeable Feed | Reels | DMs) keep their own "selected"
                // tabs in the tree, so a selected tab only counts if it's actually visible.
                if (n.isSelected && n.visibleHeight > 0) {
                    if (id != null) selIds += id
                    n.contentDesc?.let { selDescs += it.trim().lowercase() }
                }
                n.text?.let { if (texts.size < 200) texts += it }
                n.contentDesc?.let { if (texts.size < 200) texts += it }
                for (i in 0 until n.childCount) n.child(i)?.let { queue.add(it) }
            }
            return TreeSnapshot(ids, heights, selIds, selDescs, texts)
        }

        /** Human-readable dump used by the developer screen to discover new ids. */
        fun dump(root: UiNode, maxNodes: Int = 800, includeText: Boolean = true): String {
            val sb = StringBuilder()
            var count = 0
            fun walk(n: UiNode, depth: Int) {
                if (count++ >= maxNodes) return
                sb.append("  ".repeat(depth.coerceAtMost(30)))
                sb.append(n.viewId?.substringAfter(":id/") ?: "-")
                if (includeText) {
                    n.contentDesc?.let { sb.append(" desc=\"").append(it.take(40)).append('"') }
                    n.text?.let { sb.append(" text=\"").append(it.take(40)).append('"') }
                } else if (n.isSelected) {
                    // Selected bottom-nav tabs are identified by their label, so keep that one.
                    n.contentDesc?.let { sb.append(" desc=\"").append(it.take(40)).append('"') }
                }
                if (n.isSelected) sb.append(" [SELECTED]")
                sb.append('\n')
                for (i in 0 until n.childCount) n.child(i)?.let { walk(it, depth + 1) }
            }
            walk(root, 0)
            return sb.toString()
        }
    }
}
