package com.reelblocker.enforce

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.reelblocker.R

/**
 * Plain-View overlays drawn with TYPE_ACCESSIBILITY_OVERLAY, which an accessibility service
 * may show without the "draw over other apps" permission. They are never focusable, so the app
 * underneath stays the active window and detection keeps working.
 *
 * Styled to "ReelBlocker Quiet": near-black, Inter, one lime action.
 */
class Overlays(private val context: Context) {

    private companion object {
        val BG = Color.parseColor("#0B0C0E")
        val SURFACE = Color.parseColor("#141518")
        val LINE = Color.parseColor("#22242A")
        val TEXT = Color.parseColor("#F2F2F3")
        val MUTED = Color.parseColor("#8A8D94")
        val LIME = Color.parseColor("#C8F169")
    }

    private val wm = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var full: View? = null
    var fullKind: String? = null
        private set
    private var banner: View? = null

    val isFullShowing get() = full != null

    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    private fun font(res: Int): Typeface =
        runCatching { ResourcesCompat.getFont(context, res) }.getOrNull() ?: Typeface.DEFAULT

    private val regular by lazy { font(R.font.inter_regular) }
    private val medium by lazy { font(R.font.inter_medium) }
    private val semibold by lazy { font(R.font.inter_semibold) }
    private val light by lazy { font(R.font.inter_light) }

    private fun params(fullScreen: Boolean) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        if (fullScreen) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = if (fullScreen) Gravity.CENTER else Gravity.TOP }

    private fun text(s: String, size: Float, face: Typeface = regular, color: Int = TEXT) = TextView(context).apply {
        text = s
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        typeface = face
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun button(label: String, primary: Boolean, onClick: () -> Unit) = Button(context).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        typeface = medium
        stateListAnimator = null
        setTextColor(if (primary) BG else TEXT)
        background = GradientDrawable().apply {
            cornerRadius = dp(28).toFloat()
            if (primary) setColor(LIME) else { setColor(Color.TRANSPARENT); setStroke(dp(1), LINE) }
        }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply { topMargin = dp(12) }
    }

    private fun gap(h: Int) = View(context).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }

    private fun icon() = ImageView(context).apply {
        setImageResource(R.drawable.ic_blocked)
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { bottomMargin = dp(20) }
    }

    /** Full-screen panel: content centred, an optional footer pinned near the bottom. */
    private fun panel(footer: String? = null): Pair<FrameLayout, LinearLayout> {
        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.parseColor("#F70B0C0E"))
            isClickable = true // swallow touches so the feed underneath can't be used
        }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), 0, dp(28), 0)
        }
        root.addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        if (footer != null) {
            root.addView(
                text(footer, 13f, color = MUTED),
                FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = dp(56) },
            )
        }
        return root to col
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

    fun showBlock(
        title: String, message: String, onOk: () -> Unit,
        earnLabel: String?, onEarn: (() -> Unit)?, footer: String? = null,
    ) {
        val (root, p) = panel(footer)
        p.addView(icon())
        p.addView(text(title, 26f, semibold))
        p.addView(text(message, 15f, color = MUTED))
        p.addView(gap(28))
        p.addView(button("Close", true) { hideFull(); onOk() })
        if (earnLabel != null && onEarn != null) p.addView(button(earnLabel, false) { hideFull(); onEarn() })
        showFull("block", root)
    }

    /** Pause screen: a countdown, then Continue. */
    fun showFriction(seconds: Int, onContinue: () -> Unit, onLeave: () -> Unit) {
        val (root, p) = panel()
        val counter = text("$seconds", 72f, light)
        p.addView(counter)
        p.addView(text("Reels & Shorts open after the countdown.", 15f, color = MUTED))
        p.addView(gap(28))
        val cont = button("Continue", false) { hideFull(); onContinue() }.apply { isEnabled = false; alpha = 0.35f }
        p.addView(button("Leave", true) { hideFull(); onLeave() })
        p.addView(cont)
        showFull("friction", root)

        var left = seconds
        val tick = object : Runnable {
            override fun run() {
                if (full !== root) return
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
        val (root, p) = panel()
        p.addView(icon())
        p.addView(text("Locked for the night", 26f, semibold))
        p.addView(text(message, 15f, color = MUTED))
        p.addView(gap(28))
        p.addView(button("Close", true) { hideFull(); onOk() })
        showFull("sleep", root)
    }

    /** Small banner at the top that hides itself. */
    fun showNudge(message: String) = main.post {
        banner?.let { runCatching { wm.removeView(it) } }
        val v = TextView(context).apply {
            text = message
            textSize = 14f
            typeface = medium
            setTextColor(TEXT)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat(); setColor(SURFACE); setStroke(dp(1), LINE)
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

    fun showCovers(rects: List<Rect>, color: Int) = main.post {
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
                if (v.tag != r) { v.tag = Rect(r); runCatching { wm.updateViewLayout(v, lp) } }
            } else {
                val v = View(context).apply { setBackgroundColor(color); isClickable = true; tag = Rect(r) }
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
