package com.fake.ig

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

/** Screens: Home feed (feed_tab), Reels (clips_tab + pager), DMs (direct_tab, with a shared reel button). */
class MainActivity : Activity() {
    private lateinit var content: FrameLayout
    private lateinit var tabs: List<Button>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        val bar = LinearLayout(this)
        tabs = listOf(R.id.feed_tab to "Home", R.id.clips_tab to "Reels", R.id.direct_tab to "Messages").map { (id, label) ->
            Button(this).apply {
                this.id = id; text = label; contentDescription = label
                setOnClickListener { select(id) }
                bar.addView(this, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }
        root.addView(bar)
        setContentView(root)
        select(R.id.feed_tab)
    }

    private fun select(id: Int) {
        tabs.forEach { it.isSelected = it.id == id; it.setBackgroundColor(if (it.isSelected) Color.LTGRAY else Color.WHITE) }
        content.removeAllViews()
        when (id) {
            R.id.feed_tab -> content.addView(Button(this).apply {
                this.id = R.id.open_feed_reel; text = "HOME FEED: open a suggested reel"
                setOnClickListener { openShared() }
            })
            R.id.clips_tab -> content.addView(pager())
            R.id.direct_tab -> content.addView(android.widget.LinearLayout(this).apply {
                this.id = R.id.thread_view_root  // looks like an open DM thread
                addView(Button(this@MainActivity).apply {
                    this.id = R.id.open_shared_reel; text = "Open reel a friend sent"
                    setOnClickListener { openShared() }
                })
            })
        }
    }

    /** A reel opened from a DM: full-screen pager with no tab bar selected. */
    private fun openShared() {
        tabs.forEach { it.isSelected = false; it.visibility = View.GONE }
        content.removeAllViews()
        content.addView(pager())
    }

    override fun onBackPressed() {
        if (tabs.any { it.visibility == View.GONE }) { tabs.forEach { it.visibility = View.VISIBLE }; select(R.id.direct_tab); return }
        if (!tabs[0].isSelected) { select(R.id.feed_tab); return }
        super.onBackPressed()
    }

    private fun pager() = ListView(this).apply {
        id = R.id.clips_viewer_view_pager
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_list_item_1, (1..50).map { "REEL #$it\n\n\n\n\n\n\n\n\n\n\n" })
    }
}
