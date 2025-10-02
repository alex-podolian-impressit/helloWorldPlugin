package com.atakmap.android.helloworld.ara

import android.app.Activity
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.lang.ref.WeakReference
import java.util.ArrayDeque

/**
 * Hide ATAK chrome robustly WITHOUT altering layout sizing.
 * - Hides Android system bars.
 * - Best-effort hides known ids.
 * - Spatially hides any views in the left tool-stack and top-right toolbar zones.
 * - Uses INVISIBLE + alpha=0 + disabled (NOT GONE) to avoid reflow/black screens.
 * - Re-applies on layout changes and on a short timer.
 *
 * Views tagged with UiHider.keepTag() are never touched (tag your HUD).
 */
object UiHider {

    private const val KEEP_TAG = "ARA_KEEP"

    private data class HiddenView(
        val ref: WeakReference<View>,
        val vis: Int,
        val alpha: Float,
        val enabled: Boolean,
        val a11y: Int
    )

    private val hidden = mutableListOf<HiddenView>()
    private var rootRef: WeakReference<ViewGroup>? = null
    private var layoutListener: ViewTreeObserver.OnGlobalLayoutListener? = null
    private val handler = Handler(Looper.getMainLooper())
    private var rehide: Runnable? = null
    private var running = false

    fun keepTag() = KEEP_TAG

    fun hideAll(activity: Activity) {
        if (running) return
        running = true

        hideSystemBars(activity.window)

        val root = activity.window?.decorView as? ViewGroup ?: return
        rootRef = WeakReference(root)

        // 1) initial pass
        bestEffortIdHide(activity)
        spatialHide(activity, root)

        // 2) re-apply on global layout
        layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            rootRef?.get()?.let { r ->
                bestEffortIdHide(activity)
                spatialHide(activity, r)
            }
        }
        root.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)

        // 3) periodic safety pass (some widgets inflate later)
        rehide = object : Runnable {
            private var pass = 0
            override fun run() {
                if (!running) return
                rootRef?.get()?.let { r ->
                    bestEffortIdHide(activity)
                    spatialHide(activity, r)
                }
                pass++
                handler.postDelayed(this, if (pass < 10) 500L else 1500L)
            }
        }.also { handler.postDelayed(it, 350) }
    }

    fun showAll(activity: Activity) {
        if (!running) return
        running = false

        showSystemBars(activity.window)

        // remove listeners/timers
        rootRef?.get()?.viewTreeObserver?.let { vto ->
            layoutListener?.let { if (vto.isAlive) vto.removeOnGlobalLayoutListener(it) }
        }
        layoutListener = null
        rehide?.let { handler.removeCallbacks(it) }
        rehide = null
        rootRef = null

        // restore everything we touched
        hidden.forEach { s ->
            s.ref.get()?.let { v ->
                v.visibility = s.vis
                v.alpha = s.alpha
                v.isEnabled = s.enabled
                v.importantForAccessibility = s.a11y
            }
        }
        hidden.clear()
    }

    // ── passes ───────────────────────────────────────────────────────────────────

    private fun bestEffortIdHide(activity: Activity) {
        val ids = arrayOf(
            // top bar / quick toolbar
            "quick_toolbar","quickActionBar","menu_bar","maps_toolbar","map_menu_button",
            "map_quick_tools","toolbar_layout","topbar","actionbar",
            // left stack
            "zoom_widget","zoom_in","zoom_out","north_up","north_up_widget",
            "aim_point","center_on_self","map_controls","controls_container",
            // right rail
            "map_menu","hamburger","sidebar","right_toolbar",
            // debug/watermarks
            "developer_build","build_type","watermarkText","debug_overlay","dev_overlay","version_text"
        )
        ids.forEach { name ->
            val id = activity.resources.getIdentifier(name, "id", "com.atakmap.app")
            if (id != 0) activity.findViewById<View?>(id)?.let { gentleHide(it) }
        }
    }

    private fun spatialHide(activity: Activity, root: ViewGroup) {
        val dm = activity.resources.displayMetrics
        val sw = dm.widthPixels
        val sh = dm.heightPixels
        fun dp(x: Int) = (dm.density * x + 0.5f).toInt()

        // Expanded zones so we catch all variants
        val leftZone     = Rect(0, 0, dp(144), sh)          // left control column
        val topRightZone = Rect(sw - dp(420), 0, sw, dp(160)) // top-right toolbar cluster

        val stack = ArrayDeque<View>()
        stack.add(root)
        val loc = IntArray(2)
        val r = Rect()

        val minAreaPx = dp(36)                  // ignore tiny dots
        val minArea   = minAreaPx * minAreaPx
        val maxArea   = (sw * sh) / 2           // don't clear huge containers

        while (stack.isNotEmpty()) {
            val v = stack.removeFirst()

            // Skip our HUD
            if (v.tag == KEEP_TAG) continue

            if (v is ViewGroup) {
                for (i in 0 until v.childCount) stack.add(v.getChildAt(i))
            }

            if (v.width == 0 || v.height == 0) continue
            v.getLocationOnScreen(loc)
            r.set(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)

            val area = v.width * v.height
            val edge = Rect.intersects(r, leftZone) || Rect.intersects(r, topRightZone)

            if (edge && area in (minArea + 1)..maxArea) {
                gentleHide(v)
            }
        }
    }

    private fun gentleHide(v: View) {
        if (v.tag == KEEP_TAG) return
        // already hidden by us?
        if (hidden.any { it.ref.get() === v }) return

        hidden.add(
            HiddenView(
                WeakReference(v),
                v.visibility,
                v.alpha,
                v.isEnabled,
                v.importantForAccessibility
            )
        )
        // non-destructive hide (keeps layout sizes intact)
        v.alpha = 0f
        v.isEnabled = false
        v.visibility = View.INVISIBLE
        v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    // ── system bars ──────────────────────────────────────────────────────────────
    private fun hideSystemBars(window: Window?) {
        if (window == null) return
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(
            WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars()
        )
        if (Build.VERSION.SDK_INT < 30) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    private fun showSystemBars(window: Window?) {
        if (window == null) return
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.show(
            WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars()
        )
        WindowCompat.setDecorFitsSystemWindows(window, true)
        if (Build.VERSION.SDK_INT < 30) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
    }
}
