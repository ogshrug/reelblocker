package com.reelblocker.enforce

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Plain-View overlays drawn with TYPE_ACCESSIBILITY_OVERLAY, which an accessibility service
 * may show without the "draw over other apps" permission. They are never focusable, so the app
 * underneath stays the active window and detection keeps working.
 */
class Overlays(private val context: Context) {

    private val wm = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var full: View? = null
    var fullKind: String? = null
        private set
    private var banner: View? = null

    val isFullShowing get() = full != null

    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    private fun params(fullScreen: Boolean) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        if (fullScreen) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = if (fullScreen) Gravity.CENTER else Gravity.TOP }

    private fun text(s: String, size: Float, bold: Boolean = false, alpha: Int = 255) = TextView(context).apply {
        text = s
        textSize = size
        setTextColor(Color.argb(alpha, 255, 255, 255))
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(6), 0, dp(6))
    }

    private fun button(label: String, primary: Boolean, onClick: () -> Unit) = Button(context).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        setTextColor(if (primary) Color.parseColor("#101418") else Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(28).toFloat()
            if (primary) setColor(Color.parseColor("#C8F169")) else {
                setColor(Color.TRANSPARENT); setStroke(dp(1), Color.argb(120, 255, 255, 255))
            }
        }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
            topMargin = dp(10)
        }
    }

    private fun panel(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(32), dp(32), dp(32), dp(32))
        setBackgroundColor(Color.parseColor("#F20B0F14"))
        isClickable = true // swallow touches so the feed underneath can't be used
    }

    private fun showFull(kind: String, view: View) = main.post {
        hideFullNow()
        full = view
        fullKind = kind
        runCatching { wm.addView(view, params(true)) }.onFailure { full = null; fullKind = null }
    }

    fun hideFull() = main.post { hideFullNow() }

    private fun hideFullNow() {
        full?.let { runCatching { wm.removeView(it) } }
        full = null
        fullKind = null
    }

    fun showBlock(title: String, message: String, onOk: () -> Unit, earnLabel: String?, onEarn: (() -> Unit)?) {
        val p = panel()
        p.addView(text("⛔", 54f))
        p.addView(text(title, 26f, bold = true))
        p.addView(text(message, 16f, alpha = 200))
        p.addView(View(context), LinearLayout.LayoutParams(1, dp(24)))
        p.addView(button("Close", true) { hideFull(); onOk() })
        if (earnLabel != null && onEarn != null) p.addView(button(earnLabel, false) { hideFull(); onEarn() })
        showFull("block", p)
    }

    /** Pause screen: a countdown, then Continue. */
    fun showFriction(seconds: Int, onContinue: () -> Unit, onLeave: () -> Unit) {
        val p = panel()
        p.addView(text("Wait", 26f, bold = true))
        val counter = text("$seconds", 64f, bold = true)
        p.addView(counter)
        p.addView(text("Reels & Shorts open after the countdown.", 16f, alpha = 200))
        p.addView(View(context), LinearLayout.LayoutParams(1, dp(24)))
        val cont = button("Continue", false) { hideFull(); onContinue() }.apply { isEnabled = false; alpha = 0.4f }
        p.addView(button("Leave", true) { hideFull(); onLeave() })
        p.addView(cont)
        showFull("friction", p)

        var left = seconds
        val tick = object : Runnable {
            override fun run() {
                if (full !== p) return
                left--
                if (left <= 0) {
                    counter.text = "0"
                    cont.isEnabled = true; cont.alpha = 1f
                } else {
                    counter.text = "$left"
                    main.postDelayed(this, 1000)
                }
            }
        }
        main.postDelayed(tick, 1000)
    }

    fun showSleep(message: String, onOk: () -> Unit) {
        val p = panel()
        p.addView(text("🌙", 54f))
        p.addView(text("Sleep Mode", 26f, bold = true))
        p.addView(text(message, 16f, alpha = 200))
        p.addView(button("OK", true) { hideFull(); onOk() })
        showFull("sleep", p)
    }

    /** Small banner at the top that hides itself. */
    fun showNudge(message: String) = main.post {
        banner?.let { runCatching { wm.removeView(it) } }
        val v = TextView(context).apply {
            text = message
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(dp(20), dp(14), dp(20), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat(); setColor(Color.parseColor("#E6202833"))
            }
        }
        val wrap = LinearLayout(context).apply {
            setPadding(dp(16), dp(48), dp(16), 0); addView(v)
        }
        banner = wrap
        runCatching { wm.addView(wrap, params(false).apply { flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE }) }
        main.postDelayed({
            if (banner === wrap) { runCatching { wm.removeView(wrap) }; banner = null }
        }, 4500)
    }

    // ---- tab covers: patches over the Reels/Shorts tab buttons that also swallow taps ----
    private val covers = ArrayList<View>()

    fun showCovers(rects: List<android.graphics.Rect>, color: Int) = main.post {
        while (covers.size > rects.size) runCatching { wm.removeView(covers.removeAt(covers.size - 1)) }
        rects.forEachIndexed { i, r ->
            val lp = WindowManager.LayoutParams(
                r.width(), r.height(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.OPAQUE,
            ).apply { gravity = Gravity.TOP or Gravity.START; x = r.left; y = r.top }
            if (i < covers.size) {
                val v = covers[i]
                v.setBackgroundColor(color)
                // Called every frame or two while tracking; only touch the window when it actually moved.
                if (v.tag != r) { v.tag = android.graphics.Rect(r); runCatching { wm.updateViewLayout(v, lp) } }
            } else {
                val v = View(context).apply { setBackgroundColor(color); isClickable = true; tag = android.graphics.Rect(r) }
                if (runCatching { wm.addView(v, lp) }.isSuccess) covers += v
            }
        }
    }

    fun recolorCovers(color: Int) = main.post { covers.forEach { it.setBackgroundColor(color) } }

    fun hideCovers() = main.post {
        covers.forEach { runCatching { wm.removeView(it) } }
        covers.clear()
    }

    fun hideAll() = main.post {
        covers.forEach { runCatching { wm.removeView(it) } }
        covers.clear()
        hideFullNow()
        banner?.let { runCatching { wm.removeView(it) } }
        banner = null
    }
}
