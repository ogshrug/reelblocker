package com.reelblocker

import com.reelblocker.detect.DetectionRules
import com.reelblocker.detect.Detector
import com.reelblocker.detect.ScreenType
import com.reelblocker.detect.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

private class N(
    id: String? = null,
    override val contentDesc: String? = null,
    override val isSelected: Boolean = false,
    val kids: List<N> = emptyList(),
    pkg: String = "com.instagram.android",
) : UiNode {
    override val viewId = id?.let { "$pkg:id/$it" }
    override val text: String? = null
    var height: Int = 2000
    override val visibleHeight: Int get() = height
    override val childCount get() = kids.size
    override fun child(i: Int): UiNode = kids[i]
}

class DetectorTest {
    private val detector = Detector(DetectionRules.parse(File("src/main/assets/detection_rules.json").readText()))
    private val ig = "com.instagram.android"
    private val yt = "com.google.android.youtube"

    private fun root(vararg kids: N, pkg: String = ig) = N("root", kids = kids.toList(), pkg = pkg)

    private fun igTabs(selected: String) = N("tab_bar", kids = listOf(
        N("feed_tab", "Home", selected == "feed_tab"),
        N("search_tab", "Search and explore", selected == "search_tab"),
        N("clips_tab", "Reels", selected == "clips_tab"),
        N("direct_tab", "Messages", selected == "direct_tab"),
    ))

    @Test fun reelsTabIsReelsViaTab() {
        val d = detector.classify(ig, root(N("clips_viewer_view_pager"), igTabs("clips_tab")))
        assertEquals(ScreenType.REELS, d.type)
        assertTrue(d.viaTab)
    }

    @Test fun sharedReelFromDmIsReelsNotViaTab() {
        val d = detector.classify(ig, root(N("clips_viewer_view_pager"), N("clips_video_container")))
        assertEquals(ScreenType.REELS, d.type)
        assertFalse(d.viaTab)
    }

    @Test fun homeFeedExploreAndDms() {
        assertEquals(ScreenType.IG_FEED, detector.classify(ig, root(igTabs("feed_tab"))).type)
        assertEquals(ScreenType.OTHER_IN_APP, detector.classify(ig, root(igTabs("direct_tab"))).type)
        assertEquals(ScreenType.IG_EXPLORE, detector.classify(ig, root(igTabs("search_tab"))).type)
        assertEquals(ScreenType.OTHER_IN_APP, detector.classify(ig, root(igTabs("search_tab"), N("search_results_list"))).type)
    }

    @Test fun reelOpenedInsideFeedTabStillCountsAsReels() {
        val d = detector.classify(ig, root(N("clips_viewer_view_pager"), igTabs("feed_tab")))
        assertEquals(ScreenType.REELS, d.type)
        assertFalse(d.viaTab)
    }

    @Test fun youtubeShortsByTabAndByPlayer() {
        val tab = root(N("pivot_bar", pkg = yt, kids = listOf(
            N(null, "Home", false, pkg = yt), N(null, "Shorts", true, pkg = yt))), pkg = yt)
        assertEquals(ScreenType.SHORTS, detector.classify(yt, tab).type)
        assertEquals(ScreenType.SHORTS, detector.classify(yt, root(N("reel_recycler", pkg = yt), pkg = yt)).type)
        assertEquals(ScreenType.OTHER_IN_APP, detector.classify(yt, root(N("watch_player", pkg = yt), pkg = yt)).type)
    }

    @Test fun otherAppsAreOutside() {
        assertEquals(ScreenType.OUTSIDE, detector.classify("com.whatsapp", N("clips_viewer_view_pager")).type)
    }

    @Test fun youtubeHomeShelfAndHiddenPlayerAreNotShorts() {
        val shelf = N("reel_recycler", pkg = yt).apply { height = 600 }   // Shorts shelf on Home: short strip
        assertEquals(ScreenType.OTHER_IN_APP, detector.classify(yt, root(shelf, pkg = yt), screenHeight = 2400).type)
        val hidden = N("reel_player_page_container", pkg = yt).apply { height = 0 } // kept alive off-screen
        assertEquals(ScreenType.OTHER_IN_APP, detector.classify(yt, root(hidden, pkg = yt), screenHeight = 2400).type)
        val player = N("reel_recycler", pkg = yt).apply { height = 2300 }  // real full-screen player
        assertEquals(ScreenType.SHORTS, detector.classify(yt, root(player, pkg = yt), screenHeight = 2400).type)
    }

    @Test fun instagramOffscreenReelsPageDoesNotCount() {
        // Swipeable Feed | Reels | DMs: the Reels page sits off-screen with its own "Reels" tab selected.
        val offscreenReelsTab = N(null, "Reels", true).apply { height = 0 }
        val offscreenPager = N("clips_viewer_view_pager").apply { height = 0 }
        val feed = N("sticky_header_list")
        assertEquals(ScreenType.OTHER_IN_APP, detector.classify(ig, root(feed, offscreenReelsTab, offscreenPager)).type)
        // Swiped onto the Reels page: now it's visible and does count.
        val visibleReelsTab = N(null, "Reels", true)
        assertEquals(ScreenType.REELS, detector.classify(ig, root(visibleReelsTab, N("clips_viewer_view_pager"))).type)
    }
}
