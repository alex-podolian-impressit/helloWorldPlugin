package com.atakmap.android.helloworld.ara

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.atak.plugins.impl.PluginLayoutInflater
import com.atakmap.android.dropdown.DropDownReceiver
import com.atakmap.android.helloworld.plugin.R
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Marker
import com.atakmap.app.ATAKActivity
import com.atakmap.coremap.maps.coords.GeoPoint
import java.util.Locale
import java.util.UUID
import kotlin.math.max

class AraHudController(
    private val mapView: MapView,
    private val pluginContext: Context
) : DropDownReceiver(mapView), RiskAdapter.OnRiskClick {

    companion object {
        const val ACTION_TOGGLE_ARA_HUD = "com.atakmap.android.helloworld.ACTION_TOGGLE_ARA_HUD"
        const val ACTION_HIDE_ARA_HUD = "com.atakmap.android.helloworld.ACTION_HIDE_ARA_HUD"
        private const val TAG = "AraHUD"
    }

    private enum class Mode { DASHBOARD, MAP }    // DASHBOARD: left list + right details
    // MAP: no left list, right panel shows the list

    /** ATAK overlay parent container above the map. */
    private val overlayParent: RelativeLayout = run {
        val host = try {
            (mapView.context as ATAKActivity)
                .findViewById<RelativeLayout>(com.atakmap.app.R.id.map_parent)
        } catch (_: Throwable) {
            null
        }
        requireNotNull(host) { "ATAK map_parent not found; cannot attach HUD" }
    }

    // Views
    private var leftHud: View? = null                     // R.layout.ara_hud_left  (tabs + list)
    private var rightPanel: View? = null                  // R.layout.ara_right_panel_container
    private var rightPanelContent: FrameLayout? = null    // content container inside right panel
    private var togglePill: TextView? = null              // R.layout.hud_toggle_pill

    // Lists (left & right can reuse same data)
    private var leftList: RecyclerView? = null
    private var rightList: RecyclerView? = null

    // Data & markers
    private val risks: MutableList<Risk> = mutableListOf(
        Risk(
            id = "r1",
            title = "Front - Main entrance",
            kind = Risk.Kind.FIRE,
            severity = Risk.Severity.HIGH,
            lat = 51.5078,
            lon = -0.0877,
            age = "1 hr 30 min ago"
        ),
        Risk(
            id = "r2",
            title = "Left Flank",
            kind = Risk.Kind.FIRE,
            severity = Risk.Severity.HIGH,
            lat = 51.5076,
            lon = -0.0871,
            age = "30 min ago"
        ),
        Risk(
            id = "r3",
            title = "Back",
            kind = Risk.Kind.RADIATION,
            severity = Risk.Severity.MED,
            lat = 51.5073,
            lon = -0.0860,
            age = "30 min ago"
        ),
    )
    private val markers: MutableMap<String, Marker> = mutableMapOf()

    private var mode: Mode = Mode.DASHBOARD
    private var visible = false

    // ─────────────────────────────────────────────────────────────────────────────

    override fun onReceive(ctx: Context?, intent: Intent?) {
        when (intent?.action) {
            ACTION_TOGGLE_ARA_HUD -> if (visible) hide() else show()
            ACTION_HIDE_ARA_HUD -> hide()
        }
    }

    fun show() {
        Log.d(TAG, "HIDE ALL VIEWS")
        UiHider.hideAll(mapView.context as android.app.Activity)
        if (visible) return

        if (leftHud == null) {
            leftHud = PluginLayoutInflater.inflate(
                pluginContext,
                R.layout.ara_hud_left,
                overlayParent,
                false
            ).apply {
                tag = UiHider.keepTag()
                setupLeftHud(this)
            }
        }
        if (rightPanel == null) {
            rightPanel = PluginLayoutInflater.inflate(
                pluginContext,
                R.layout.ara_right_panel_container,
                overlayParent,
                false
            ).apply {
                tag = UiHider.keepTag()
                rightPanelContent = findViewById(R.id.panelContent)
                setupRightPanelHeader(this)
            }
        }
        if (togglePill == null) {
            togglePill = (PluginLayoutInflater.inflate(
                pluginContext,
                R.layout.hud_toggle_pill,
                overlayParent,
                false
            ) as TextView).apply {
                tag = UiHider.keepTag()
                setOnClickListener {
                    toggleMode()
                }
            }
        }

        // Attach after parent is measured to avoid width=0 math
        overlayParent.post {
            val parentW = overlayParent.width
            val parentH = overlayParent.height
            if (parentW == 0 || parentH == 0) {
                overlayParent.post { show() }
                return@post
            }

            // --- Sizing: gap between left HUD and right panel, and edge padding ---
            val gap = dp(12)
            val side = dp(8)
            val minLeft = dp(280)
            val minRight = dp(320)

            var rightW = max(minRight, (parentW * 0.34f).toInt())
            var leftW = parentW - rightW - gap - side
            if (leftW < minLeft) {
                rightW = max(minRight, parentW - minLeft - gap - side)
                leftW = parentW - rightW - gap - side
            }
            if (leftW < minLeft) {
                rightW = minRight
                leftW = max(minLeft, parentW - rightW - gap - side)
            }

            // Left HUD position
            val lpLeft =
                RelativeLayout.LayoutParams(leftW, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    addRule(RelativeLayout.ALIGN_PARENT_START)
                    addRule(RelativeLayout.ALIGN_PARENT_TOP)
                    leftMargin = side
                    topMargin = side
                    rightMargin = gap
                }
            // Right panel position
            val lpRight =
                RelativeLayout.LayoutParams(rightW, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    addRule(RelativeLayout.ALIGN_PARENT_END)
                    addRule(RelativeLayout.ALIGN_PARENT_TOP)
                }
            // Toggle pill position (top-left on the map, always visible)
            val lpPill =
                RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply {
                    addRule(RelativeLayout.ALIGN_PARENT_START)
                    addRule(RelativeLayout.ALIGN_PARENT_TOP)
                    leftMargin = side
                    topMargin = side
                }

            // Attach (avoid duplicates)
            detachIfAttached(leftHud)
            detachIfAttached(rightPanel)
            detachIfAttached(togglePill)

            overlayParent.addView(leftHud, lpLeft)
            overlayParent.addView(rightPanel, lpRight)
            overlayParent.addView(togglePill, lpPill)

            // Default panel content for DASHBOARD mode is the incident details
            mode = Mode.DASHBOARD
            applyModeUi()

            visible = true
            Log.d(TAG, "HUD shown; parent=${parentW}x${parentH}, left=$leftW, right=$rightW")
        }

        // Ensure markers for all risks exist/reflect severity/kind
        ensureMarkers()
    }

    fun hide() {
        UiHider.showAll(mapView.context as android.app.Activity)
        detachIfAttached(leftHud)
        detachIfAttached(rightPanel)
        detachIfAttached(togglePill)
        visible = false
        Log.d(TAG, "HUD hidden")
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Mode & UI

    private fun toggleMode() {
        mode = if (mode == Mode.DASHBOARD) Mode.MAP else Mode.DASHBOARD
        applyModeUi()
    }

    private fun applyModeUi() {
        when (mode) {
            Mode.DASHBOARD -> {
                // Left list visible; right panel shows incident details
                leftHud?.visibility = View.VISIBLE
                inflateRightPanelDetails()
                setTogglePill(
                    text = pluginContext.getString(R.string.map_view),       // "Map view"
                    iconRes = android.R.drawable.ic_dialog_map,
                    bg = R.drawable.bg_pill_white_translucent,
                    textColorRes = android.R.color.white
                )
            }

            Mode.MAP -> {
                // Hide left overlay; right panel shows the same list (dashboard list)
                leftHud?.visibility = View.GONE
                inflateRightPanelList()
                setTogglePill(
                    text = pluginContext.getString(R.string.dashboard_view), // "Dashboard view"
                    iconRes = android.R.drawable.ic_menu_sort_by_size,
                    bg = R.drawable.bg_pill_black_translucent,
                    textColorRes = android.R.color.white
                )
            }
        }
    }

    private fun setTogglePill(text: String, iconRes: Int, bg: Int, textColorRes: Int) {
        togglePill?.apply {
            this.text = "  $text" // little left padding before text
            setTextColor(ContextCompat.getColor(context, textColorRes))
            background = ContextCompat.getDrawable(context, bg)
            val d: Drawable? = ContextCompat.getDrawable(context, iconRes)
            setCompoundDrawablesWithIntrinsicBounds(d, null, null, null)
            compoundDrawablePadding = dp(6)
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Setup & inflaters

    private fun setupLeftHud(root: View) {
        val tabSectors = root.findViewById<View>(R.id.tabSectors)
        val tabAll = root.findViewById<View>(R.id.tabAllHazards)
        tabSectors.isSelected = true
        tabSectors.setOnClickListener { tabSectors.isSelected = true; tabAll.isSelected = false }
        tabAll.setOnClickListener { tabSectors.isSelected = false; tabAll.isSelected = true }

        leftList = root.findViewById<RecyclerView>(R.id.riskList).apply {
            layoutManager = LinearLayoutManager(pluginContext, RecyclerView.VERTICAL, false)
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            adapter = RiskAdapter(risks, this@AraHudController)
        }
    }

    private fun setupRightPanelHeader(root: View) {
        // Close button
        root.findViewById<View>(R.id.btnClose)?.setOnClickListener { hide() }
    }

    private fun inflateRightPanelDetails() {
        rightPanelContent?.let { container ->
            container.removeAllViews()
            LayoutInflater.from(container.context)
                .inflate(R.layout.ara_right_panel_details, container, true)
        }
    }

    private fun inflateRightPanelList() {
        rightPanelContent?.let { container ->
            container.removeAllViews()
            LayoutInflater.from(container.context)
                .inflate(R.layout.ara_right_panel_list, container, true)
            // Bind the list with the same data/behavior as the left one
            rightList = container.findViewById<RecyclerView>(R.id.rightRiskList).apply {
                layoutManager = LinearLayoutManager(pluginContext, RecyclerView.VERTICAL, false)
                isVerticalScrollBarEnabled = true
                isScrollbarFadingEnabled = false
                adapter = RiskAdapter(risks, this@AraHudController)
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Markers & actions

    private fun ensureMarkers() {
        for (r in risks) {
            val existing = markers[r.id]
            if (existing == null) {
                val m = Marker(GeoPoint(r.lat, r.lon), UUID.randomUUID().toString()).apply {
                    title = r.title
                    type = typeFor(r)             // custom iconset type string
                    clickable = true
                }
                mapView.rootGroup.addItem(m)
                markers[r.id] = m
            } else {
                existing.point = GeoPoint(r.lat, r.lon)
                existing.type = typeFor(r)
            }
        }
    }

    /** Map the risk to a symbol type expected by your **custom iconset**. */
    private fun typeFor(r: Risk): String {
        // Example naming: "ara-haz-fire-high", "ara-haz-radiation-med", etc.
        val k = when (r.kind) {
            Risk.Kind.FIRE -> "fire"
            Risk.Kind.DROWN -> "drown"
            Risk.Kind.RADIATION -> "radiation"
            Risk.Kind.CHEMICAL -> "chemical"
            Risk.Kind.OTHER -> "generic"
        }
        val s = when (r.severity) {
            Risk.Severity.HIGH -> "high"
            Risk.Severity.MED -> "med"
            Risk.Severity.LOW -> "low"
        }
        return "ara-haz-$k-$s"
    }

    override fun onRiskClick(risk: Risk) {
        val gp = GeoPoint(risk.lat, risk.lon)
        mapView.mapController.panTo(gp, true)

        val m = Marker(gp, UUID.randomUUID().toString())
        m.title = risk.title
        m.type = "ara-" + risk.severity.name.lowercase(Locale.getDefault())
        m.clickable = true
        mapView.rootGroup.addItem(m)
    }

    // ─────────────────────────────────────────────────────────────────────────────

    override fun disposeImpl() {
        hide()
        leftList?.adapter = null
        rightList?.adapter = null
    }

    private fun detachIfAttached(v: View?) {
        (v?.parent as? ViewGroup)?.removeView(v)
    }

    private fun dp(v: Int): Int {
        val d = pluginContext.resources.displayMetrics.density
        return (v * d + 0.5f).toInt()
    }
}
