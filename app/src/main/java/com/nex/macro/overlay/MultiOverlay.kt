package com.nex.macro.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Toast
import com.nex.macro.R
import com.nex.macro.core.ConfigStore
import com.nex.macro.core.Jitter
import com.nex.macro.core.LoadedConfig
import com.nex.macro.core.MacroTarget
import com.nex.macro.core.Prefs
import com.nex.macro.core.Step
import com.nex.macro.core.StopRule
import com.nex.macro.core.TargetType
import com.nex.macro.service.ClickerService
import com.nex.macro.ui.ConfigDialogs
import com.nex.macro.ui.TargetDialog
import com.nex.macro.ui.UiKit
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Overlay mode multi target.
 *
 * Panel: ▶ (mulai/jeda) · ＋ (tap: target klik, tahan: target swipe) · － (tap: hapus terakhir, tahan: hapus semua)
 *        · ⚙ (konfigurasi) · › (tap: ciutkan, tahan: pindahkan panel)
 * Tap sebuah target membuka dialog pengaturannya. Target dijalankan berurutan lalu berulang dari awal.
 */
class MultiOverlay(private val svc: ClickerService) {

    private val ctx: Context = ContextThemeWrapper(svc, R.style.Theme_NexMacro)
    private val wm: WindowManager = svc.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val rnd = java.util.Random()

    private val targetSize = UiKit.dp(ctx, 56)
    private val panelW = UiKit.dp(ctx, 56)

    private class Handle(val view: TargetView, val lp: WindowManager.LayoutParams)

    private class Entry(val model: MacroTarget) {
        lateinit var start: Handle
        var end: Handle? = null
    }

    private val entries = mutableListOf<Entry>()

    /** Stop After sesi ini: ikut tersimpan/termuat bersama konfigurasi, terpisah dari Pengaturan - Multi Target. */
    private var sessionStop: StopRule = Prefs.multiStop

    private lateinit var panel: LinearLayout
    private lateinit var panelLp: WindowManager.LayoutParams
    private lateinit var panelBg: GradientDrawable
    private lateinit var lineView: LineView
    private lateinit var lineLp: WindowManager.LayoutParams
    private lateinit var btnPlay: ImageButton
    private lateinit var btnAdd: ImageButton
    private lateinit var btnRemove: ImageButton
    private lateinit var btnSettings: ImageButton
    private lateinit var btnClose: ImageButton
    private lateinit var btnToggle: ImageButton

    private var collapsed = false
    private var running = false
    private var attached = false

    // ---- state eksekusi ----
    private var cursor = 0
    private var current: MacroTarget? = null
    private var repeatLeft = 0
    private var pendingDisable: MacroTarget? = null

    /**
     * Seperti ori: target yang "dinonaktifkan setelah N putaran" hanya dilewati dan tampil abu-abu selama
     * proses berjalan. Status aktif di data (MacroTarget.enabled) tidak pernah diubah, jadi ▶ berikutnya
     * langsung menjalankan semua target tanpa perlu diaktifkan manual. Pakai identitas objek, bukan equals.
     */
    private val autoOff: MutableSet<MacroTarget> =
        java.util.Collections.newSetFromMap(java.util.IdentityHashMap())

    private fun isOn(t: MacroTarget) = t.enabled && t !in autoOff
    private var lastPicked = -1
    private var cycles = 0
    private var runLimit = -1

    // =============================================================== tampil / sembunyi

    fun show(autoLoad: Boolean = false, configName: String? = null) {
        lineView = LineView(ctx)
        lineLp = OverlayUtils.params(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, false)
        lineLp.x = 0
        lineLp.y = 0
        wm.addView(lineView, lineLp)

        buildPanel()
        wm.addView(panel, panelLp)
        dockView = View(ctx).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#442563EB"))
            visibility = View.INVISIBLE
        }
        dockLp = OverlayUtils.params(panelW, panelExpandedH, false)
        wm.addView(dockView, dockLp)
        attached = true
        rememberScreen()
        applyState()

        val name = configName ?: Prefs.currentConfig.takeIf { autoLoad && it.isNotEmpty() }
        // Seperti ori: "konfigurasi aktif" hanya hidup selama overlay; sesi baru selalu mulai tanpa konfigurasi aktif
        Prefs.currentConfig = ""
        if (name != null) {
            ConfigStore.load(ctx, name)?.let { cfg ->
                Prefs.currentConfig = name
                sessionStop = cfg.stop
                replaceTargets(cfg.targets, cfg.rot)
            }
        }
    }

    fun hide() {
        attached = false
        removeAllEntries()
        if (::panel.isInitialized) {
            try {
                wm.removeViewImmediate(panel)
            } catch (_: Exception) {
            }
        }
        if (::lineView.isInitialized) {
            try {
                wm.removeViewImmediate(lineView)
            } catch (_: Exception) {
            }
        }
        if (::dockView.isInitialized) {
            try {
                wm.removeViewImmediate(dockView)
            } catch (_: Exception) {
            }
        }
    }

    // =============================================================== panel

    @SuppressLint("ClickableViewAccessibility")
    private fun buildPanel() {
        panelBg = OverlayUtils.roundBg(NexColors.SURFACE, NexColors.PRIMARY, 18, ctx)
        panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBg
            val p = UiKit.dp(ctx, 4)
            setPadding(p, p, p, p)
        }

        btnPlay = OverlayUtils.iconButton(ctx, R.drawable.ic_play, 48).apply {
            // Seperti ori: ▶ bereaksi saat jari menekan (bukan saat dilepas); menekan saat berjalan = berhenti.
            setOnTouchListener { v, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                    if (running) {
                        stopRun()
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    } else {
                        startRun()
                    }
                    true
                } else false
            }
        }
        btnAdd = OverlayUtils.iconButton(ctx, R.drawable.ic_add, 48).apply {
            stopOnTouch(this)
            setOnClickListener { if (!running) addTarget(false) }
            setOnLongClickListener {
                if (!running) {
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    addTarget(true)
                }
                true
            }
        }
        btnRemove = OverlayUtils.iconButton(ctx, R.drawable.ic_remove, 48).apply {
            stopOnTouch(this)
            setOnClickListener { if (!running) removeLast() }
            setOnLongClickListener {
                if (!running) {
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    removeAllEntries()
                }
                true
            }
        }
        btnSettings = OverlayUtils.iconButton(ctx, R.drawable.ic_settings, 48).apply {
            stopOnTouch(this)
            setOnClickListener {
                if (!running) {
                    ConfigDialogs.showSettings(
                        ctx, true,
                        getTargets = { clampForSave(); entries.map { it.model } },
                        getStop = { sessionStop },
                        setStop = { sessionStop = it },
                        onLoaded = { cfg: LoadedConfig -> replaceTargets(cfg.targets, cfg.rot) },
                    )
                }
            }
        }
        btnClose = OverlayUtils.iconButton(ctx, R.drawable.ic_close, 48).apply {
            setOnClickListener { svc.hideOverlays() }
        }
        btnToggle = OverlayUtils.iconButton(ctx, R.drawable.ic_chevron_right, 48)
        attachToggleTouch(btnToggle)

        panel.addView(btnPlay)
        panel.addView(btnAdd)
        panel.addView(btnRemove)
        panel.addView(btnSettings)
        panel.addView(btnClose)
        panel.addView(btnToggle)

        measurePanel()
        val s = OverlayUtils.screen(wm)
        panelLp = OverlayUtils.params(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
        )
        // Seperti ori: awalnya menempel di tepi kanan dan di tengah layar secara vertikal
        panelLp.x = s.width() - panelW
        panelLp.y = (s.height() - panelExpandedH) / 2
        dock = Dock.RIGHT
    }

    private enum class Dock { NONE, LEFT, RIGHT }

    private var dock = Dock.RIGHT
    private lateinit var dockView: View
    private lateinit var dockLp: WindowManager.LayoutParams
    private var panelExpandedH = 0
    private var panelCollapsedH = 0
    private var expandedX = 0
    private var expandedY = 0

    private fun measurePanel() {
        val spec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        val full = listOf(btnPlay, btnAdd, btnRemove, btnSettings)
        btnClose.visibility = View.GONE
        panel.measure(spec, spec)
        panelExpandedH = panel.measuredHeight
        full.forEach { it.visibility = View.GONE }
        btnClose.visibility = View.VISIBLE
        panel.measure(spec, spec)
        panelCollapsedH = panel.measuredHeight
        full.forEach { it.visibility = View.VISIBLE }
        btnClose.visibility = View.GONE
    }

    /** Seperti ori: menyentuh tombol panel saat berjalan langsung menghentikan proses. */
    @SuppressLint("ClickableViewAccessibility")
    private fun stopOnTouch(v: View) {
        v.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN && running) stopRun()
            false
        }
    }

    /** Panel berada di separuh kiri layar (aturan ori: x < lebar/2 - lebarPanel/2). */
    private fun panelOnLeft(): Boolean = panelLp.x < OverlayUtils.screen(wm).width() / 2 - panelW / 2

    private fun updateToggleIcon() {
        val left = panelOnLeft()
        val chevronLeft = if (collapsed) !left else left
        btnToggle.setImageResource(if (chevronLeft) R.drawable.ic_chevron_left else R.drawable.ic_chevron_right)
    }

    /** Menempelkan panel ke tepi sesuai status dock (seperti l() di ori). */
    private fun snapDock() {
        val s = OverlayUtils.screen(wm)
        when (dock) {
            Dock.LEFT -> panelLp.x = 0
            Dock.RIGHT -> panelLp.x = s.width() - panelW
            Dock.NONE -> {}
        }
        updateLayout(panel, panelLp)
    }

    /** Setelah layar diputar: tempel ulang ke tepi (seperti ori); status bebas hanya dijaga di dalam layar. */
    private fun redockPanel() {
        val s = OverlayUtils.screen(wm)
        if (collapsed) {
            when (dock) {
                Dock.LEFT -> expandedX = 0
                Dock.RIGHT -> expandedX = s.width() - panelW
                Dock.NONE -> {}
            }
            expandedX = expandedX.coerceIn(0, (s.width() - panelW).coerceAtLeast(0))
            expandedY = expandedY.coerceIn(0, (s.height() - panelExpandedH).coerceAtLeast(0))
            val left = expandedX < s.width() / 2 - panelW / 2
            panelLp.x = if (left) 0 else s.width() - panelW
            panelLp.y = expandedY + panelExpandedH - panelCollapsedH
        } else {
            when (dock) {
                Dock.LEFT -> panelLp.x = 0
                Dock.RIGHT -> panelLp.x = s.width() - panelW
                Dock.NONE -> {}
            }
            panelLp.x = panelLp.x.coerceIn(0, (s.width() - panelW).coerceAtLeast(0))
            panelLp.y = panelLp.y.coerceIn(0, (s.height() - panelExpandedH).coerceAtLeast(0))
        }
        updateToggleIcon()
        updateLayout(panel, panelLp)
    }

    /** Tap = ciutkan/bentangkan. Tahan lalu geser = pindahkan panel (menempel ke tepi bila dekat), seperti ori. */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachToggleTouch(v: View) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragMode = false
        var moved = false
        val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        val longPress = Runnable {
            if (!running && !collapsed) {
                dragMode = true
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (running) stopRun()
                    downX = e.rawX; downY = e.rawY
                    startX = panelLp.x; startY = panelLp.y
                    dragMode = false; moved = false
                    handler.postDelayed(longPress, 450)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (dragMode) {
                        panelLp.x = (startX + dx).toInt()
                        panelLp.y = (startY + dy).toInt()
                        updateLayout(panel, panelLp)
                        val s = OverlayUtils.screen(wm)
                        if (panelLp.x < panelW) {
                            dockLp.x = 0; dockLp.y = panelLp.y
                            updateLayout(dockView, dockLp)
                            dockView.visibility = View.VISIBLE
                            dock = Dock.LEFT
                        } else if (panelLp.x > s.width() - panelW * 2) {
                            dockLp.x = s.width() - panelW; dockLp.y = panelLp.y
                            updateLayout(dockView, dockLp)
                            dockView.visibility = View.VISIBLE
                            dock = Dock.RIGHT
                        } else {
                            dockView.visibility = View.INVISIBLE
                            dock = Dock.NONE
                        }
                        updateToggleIcon()
                    } else if (hypot(dx, dy) > slop) {
                        moved = true
                        handler.removeCallbacks(longPress)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPress)
                    if (dragMode) {
                        dockView.visibility = View.INVISIBLE
                        snapDock()
                        updateToggleIcon()
                    } else if (!moved && e.actionMasked == MotionEvent.ACTION_UP) {
                        toggleCollapse()
                    }
                    dragMode = false
                }
            }
            true
        }
    }

    private fun toggleCollapse() {
        val sw = OverlayUtils.screen(wm).width()
        if (!collapsed) {
            // Seperti ori: panel menjadi tab kecil di tepi layar (sisi terdekat), rata bawah dengan panel semula
            val left = panelOnLeft()
            expandedX = panelLp.x
            expandedY = panelLp.y
            panelLp.x = if (left) 0 else sw - panelW
            panelLp.y = expandedY + panelExpandedH - panelCollapsedH
            collapsed = true
        } else {
            panelLp.x = expandedX
            panelLp.y = expandedY
            collapsed = false
        }
        applyState()
    }

    /** Menyinkronkan tampilan panel & target dengan state (running / collapsed). */
    private fun applyState() {
        if (!attached) return
        btnPlay.setImageResource(if (running) R.drawable.ic_pause else R.drawable.ic_play)
        updateToggleIcon()
        btnPlay.visibility = if (collapsed) View.GONE else View.VISIBLE
        btnAdd.visibility = if (collapsed) View.GONE else View.VISIBLE
        btnRemove.visibility = if (collapsed) View.GONE else View.VISIBLE
        btnSettings.visibility = if (collapsed) View.GONE else View.VISIBLE
        btnClose.visibility = if (collapsed) View.VISIBLE else View.GONE

        for (b in listOf(btnAdd, btnRemove, btnSettings)) {
            b.alpha = if (running) 0.35f else 1f
        }
        panelBg.setColor(if (running) NexColors.SUCCESS_BG else NexColors.SURFACE)
        panelBg.setStroke(UiKit.dp(ctx, 2), if (running) NexColors.SUCCESS else NexColors.PRIMARY)

        val visible = !collapsed && (!running || Prefs.multiShowActive)
        for (e in entries) {
            for (h in listOfNotNull(e.start, e.end)) {
                OverlayUtils.setTouchable(h.lp, !running)
                h.view.visibility = if (visible) View.VISIBLE else View.INVISIBLE
                updateLayout(h.view, h.lp)
            }
        }
        lineView.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        updateLayout(panel, panelLp)
    }

    private fun updateLayout(v: View, lp: WindowManager.LayoutParams) {
        try {
            wm.updateViewLayout(v, lp)
        } catch (_: IllegalArgumentException) {
        }
    }

    // =============================================================== rotasi layar

    private var prevRot = -1
    private var prevW = 0
    private var prevH = 0

    @Suppress("DEPRECATION")
    private fun rotation(): Int = wm.defaultDisplay.rotation

    private fun rememberScreen() {
        val s = OverlayUtils.screen(wm)
        prevW = s.width(); prevH = s.height(); prevRot = rotation()
    }

    /**
     * Seperti ori ("pertahankan posisi di layar"): saat layar diputar, target dipindah ke titik
     * fisik yang sama pada layar, bukan dibiarkan di koordinat piksel lama.
     */
    fun onScreenChanged() {
        if (!attached || prevRot < 0) return
        val rot = rotation()
        val s = OverlayUtils.screen(wm)
        if (rot != prevRot) {
            val d = (rot - prevRot + 4) % 4
            val w0 = prevW
            val h0 = prevH
            fun mx(x: Int, y: Int) = when (d) { 1 -> y; 3 -> h0 - y; else -> w0 - x }
            fun my(x: Int, y: Int) = when (d) { 1 -> w0 - x; 3 -> x; else -> h0 - y }
            for (e in entries) {
                val m = e.model
                val nx = mx(m.x, m.y); val ny = my(m.x, m.y)
                val nx2 = mx(m.x2, m.y2); val ny2 = my(m.x2, m.y2)
                m.x = nx.coerceIn(0, s.width()); m.y = ny.coerceIn(0, s.height())
                m.x2 = nx2.coerceIn(0, s.width()); m.y2 = ny2.coerceIn(0, s.height())
                e.start.lp.x = m.x - targetSize / 2
                e.start.lp.y = m.y - targetSize / 2
                updateLayout(e.start.view, e.start.lp)
                e.end?.let {
                    it.lp.x = m.x2 - targetSize / 2
                    it.lp.y = m.y2 - targetSize / 2
                    updateLayout(it.view, it.lp)
                }
            }
            refreshLines()
        }
        prevW = s.width(); prevH = s.height(); prevRot = rot
        redockPanel()
    }

    // =============================================================== target

    private fun limits(): Rect {
        val s = OverlayUtils.screen(wm)
        val half = targetSize / 2
        return Rect(-half, -half, s.width() - half, s.height() - half)
    }

    private fun addTarget(swipe: Boolean) {
        val s = OverlayUtils.screen(wm)
        // Seperti ori: target baru muncul menempel di samping panel, sejajar bagian atas panel
        val pw = if (panel.width > 0) panel.width else panelW
        val panelOnLeft = panelLp.x + pw / 2 < s.width() / 2
        // Persis ori: sisi kiri target menempel di kanan panel (bila panel di separuh kiri layar), atau sisi kanan target menempel di kiri panel
        // Geser (ori): titik mulai di kiri, titik akhir tepat satu ukuran target di kanannya
        val cx = if (!swipe) {
            if (panelOnLeft) panelLp.x + pw + targetSize / 2 else panelLp.x - targetSize / 2
        } else {
            if (panelOnLeft) panelLp.x + pw + targetSize / 2 else panelLp.x - targetSize / 2 - targetSize
        }
        val cy = panelLp.y + targetSize / 2
        val m = MacroTarget(
            type = if (swipe) TargetType.SWIPE else TargetType.CLICK,
            x = cx.coerceIn(0, s.width()),
            y = cy.coerceIn(0, s.height()),
            x2 = (cx + targetSize).coerceIn(0, s.width()),
            y2 = cy.coerceIn(0, s.height()),
            startDelay = Prefs.multiStartDelay,
            endDelay = Prefs.multiEndDelay,
            // Seperti ori: durasi geser memakai pengaturan apa adanya (tanpa minimal 200 ms)
            duration = Prefs.multiDuration,
            radius = Prefs.multiRadius,
            startRand = Prefs.multiStartRand,
            endRand = Prefs.multiEndRand,
        )
        createEntry(m)
    }

    private fun createEntry(model: MacroTarget): Entry {
        val e = Entry(model)
        e.start = makeHandle(e, false)
        if (model.type == TargetType.SWIPE) e.end = makeHandle(e, true)
        entries.add(e)
        refreshLabels()
        refreshLines()
        applyState()
        return e
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeHandle(e: Entry, isEnd: Boolean): Handle {
        val view = TargetView(ctx).apply {
            this.isEnd = isEnd
            targetEnabled = e.model.enabled
        }
        val lp = OverlayUtils.params(targetSize, targetSize)
        val cx = if (isEnd) e.model.x2 else e.model.x
        val cy = if (isEnd) e.model.y2 else e.model.y
        lp.x = cx - targetSize / 2
        lp.y = cy - targetSize / 2
        view.setOnTouchListener(
            DragTouch(
                wm = wm, view = view, lp = lp,
                limits = ::limits,
                canDrag = { !running },
                onMove = {
                    if (isEnd) {
                        e.model.x2 = lp.x + targetSize / 2
                        e.model.y2 = lp.y + targetSize / 2
                    } else {
                        e.model.x = lp.x + targetSize / 2
                        e.model.y = lp.y + targetSize / 2
                    }
                    refreshLines()
                },
                onTap = { if (!running) editEntry(e) },
                exactOri = true,
            )
        )
        wm.addView(view, lp)
        return Handle(view, lp)
    }

    private fun removeEntry(e: Entry) {
        for (h in listOfNotNull(e.start, e.end)) {
            try {
                wm.removeViewImmediate(h.view)
            } catch (_: Exception) {
            }
        }
        entries.remove(e)
        refreshLabels()
        refreshLines()
    }

    /** Seperti ori: koordinat dibatasi 1..(lebar-1) dan 1..(tinggi-1) saat konfigurasi disimpan. */
    private fun clampForSave() {
        val s = OverlayUtils.screen(wm)
        for (e in entries) {
            val m = e.model
            m.x = m.x.coerceIn(1, s.width() - 1); m.y = m.y.coerceIn(1, s.height() - 1)
            if (m.type == TargetType.SWIPE) {
                m.x2 = m.x2.coerceIn(1, s.width() - 1); m.y2 = m.y2.coerceIn(1, s.height() - 1)
            }
        }
    }

    private fun removeLast() {
        entries.lastOrNull()?.let { removeEntry(it) }
    }

    private fun removeAllEntries() {
        for (e in entries.toList()) removeEntry(e)
        entries.clear()
        if (::lineView.isInitialized) refreshLines()
    }

    /**
     * Seperti ori: konfigurasi yang disimpan pada arah layar berbeda diputar dulu ke arah layar sekarang,
     * sehingga tiap target jatuh di titik fisik yang sama.
     */
    private fun rotateLoaded(list: List<MacroTarget>, savedRot: Int) {
        if (savedRot !in 0..3) return
        val cur = rotation()
        if (cur == savedRot) return
        val s = OverlayUtils.screen(wm)
        val d = (cur - savedRot + 4) % 4
        val w0 = if (d == 2) s.width() else s.height()
        val h0 = if (d == 2) s.height() else s.width()
        fun mx(x: Int, y: Int) = when (d) { 1 -> y; 3 -> h0 - y; else -> w0 - x }
        fun my(x: Int, y: Int) = when (d) { 1 -> w0 - x; 3 -> x; else -> h0 - y }
        for (m in list) {
            val nx = mx(m.x, m.y); val ny = my(m.x, m.y)
            val nx2 = mx(m.x2, m.y2); val ny2 = my(m.x2, m.y2)
            m.x = nx.coerceIn(0, s.width()); m.y = ny.coerceIn(0, s.height())
            m.x2 = nx2.coerceIn(0, s.width()); m.y2 = ny2.coerceIn(0, s.height())
        }
    }

    private fun replaceTargets(list: List<MacroTarget>, savedRot: Int = -1) {
        rotateLoaded(list, savedRot)
        removeAllEntries()
        val s = OverlayUtils.screen(wm)
        for (m in list) {
            m.x = m.x.coerceIn(0, s.width()); m.y = m.y.coerceIn(0, s.height())
            m.x2 = m.x2.coerceIn(0, s.width()); m.y2 = m.y2.coerceIn(0, s.height())
            createEntry(m)
        }
    }

    private fun refreshLabels() {
        entries.forEachIndexed { i, e ->
            val n = (i + 1).toString()
            e.start.view.label = n
            e.start.view.targetEnabled = isOn(e.model)
            e.start.view.sub = if (e.model.type == TargetType.SWIPE) ctx.getString(R.string.label_start) else null
            e.end?.view?.let {
                it.label = n
                it.sub = ctx.getString(R.string.label_end)
                it.targetEnabled = isOn(e.model)
            }
        }
    }

    private fun refreshLines() {
        val segs = entries.filter { it.model.type == TargetType.SWIPE }.map {
            floatArrayOf(it.model.x.toFloat(), it.model.y.toFloat(), it.model.x2.toFloat(), it.model.y2.toFloat())
        }
        lineView.setSegments(segs)
    }

    private fun editEntry(e: Entry) {
        // Seperti ori: bila programmability dimatikan, mengetuk target tidak membuka apa pun
        if (!Prefs.multiProgrammability) return
        val number = entries.indexOf(e) + 1
        TargetDialog.show(
            ctx, true, number, e.model, Prefs.multiProgrammability,
            object : TargetDialog.Callbacks {
                override fun onRemove() = removeEntry(e)
                override fun onChanged() = refreshLabels()
            },
        )
    }

    // =============================================================== eksekusi

    fun startIfIdle() {
        if (!running && attached) startRun()
    }

    private fun startRun() {
        if (running) return
        if (entries.none { it.model.enabled }) {
            Toast.makeText(ctx, R.string.toast_add_target_first, Toast.LENGTH_SHORT).show()
            return
        }
        autoOff.clear()
        for (e in entries) e.model.runCount = 0
        refreshLabels()
        cursor = 0
        current = null
        repeatLeft = 0
        lastPicked = -1
        cycles = 0
        pendingDisable = null
        val rule = sessionStop
        runLimit = rule.runLimit()
        running = true
        applyState()
        svc.beginRun()

        val engine = svc.engine
        engine.onStepStart = { tag -> setActive(tag, true) }
        engine.onStepEnd = { tag -> setActive(tag, false); applyPendingDisable(tag) }
        engine.onStopped = {
            running = false
            for (e in entries) {
                e.start.view.active = false
                e.end?.view?.active = false
            }
            // Seperti ori (f()): tampilan abu-abu karena mati otomatis dikembalikan begitu proses berhenti
            autoOff.clear()
            pendingDisable = null
            if (attached) {
                refreshLabels()
                applyState()
            }
        }
        engine.start(-1, rule.durationMillis(), rule.atMillis()) { nextStep() }
    }

    private fun stopRun() {
        svc.userPause()
    }

    private fun setActive(tag: Any?, on: Boolean) {
        val m = tag as? MacroTarget ?: return
        entries.firstOrNull { it.model === m }?.let {
            it.start.view.active = on
            it.end?.view?.active = on
        }
    }

    /** Mengambil langkah berikutnya: menghormati Repeat, Disable After, dan target nonaktif. */
    private fun nextStep(): Step? {
        val prog = true // seperti ori: nilai tiap target selalu dipakai, tak peduli pengaturan programmability
        val list = entries.map { it.model }
        if (list.isEmpty()) return null
        // Seperti ori: batas putaran dicek sebelum tiap langkah (batas 0 = tidak mengetuk sama sekali)
        if (runLimit >= 0 && cycles >= runLimit) return null

        val cur = current
        if (cur != null && repeatLeft > 0 && isOn(cur) && list.contains(cur)) {
            repeatLeft--
            return execute(cur, prog)
        }
        val n = list.size
        for (i in 0 until n) {
            val k = (cursor + i) % n
            val t = list[k]
            if (isOn(t)) {
                // k <= lastPicked berarti satu putaran penuh sudah selesai
                if (k <= lastPicked) {
                    cycles++
                    if (runLimit >= 0 && cycles >= runLimit) return null
                }
                lastPicked = k
                cursor = (k + 1) % n
                current = t
                // Repeat N = 1 eksekusi + N pengulangan per putaran (sama dengan referensi)
                repeatLeft = if (prog) t.repeat.coerceAtLeast(0) else 0
                return execute(t, prog)
            }
        }
        return null
    }

    private fun execute(t: MacroTarget, prog: Boolean): Step {
        val step = buildStep(t, prog)
        // "Nonaktifkan setelah" menghitung putaran penuh: satu putaran = eksekusi pertama + semua
        // pengulangannya. Hitung hanya saat eksekusi terakhir dari putaran ini (repeatLeft == 0).
        if (repeatLeft == 0) {
            t.runCount++
            if (prog && t.disableAfter > 0 && t.runCount >= t.disableAfter) pendingDisable = t
        }
        return step
    }

    /** Dipanggil setelah gestur selesai: baru sekarang target boleh dimatikan otomatis. */
    private fun applyPendingDisable(tag: Any?) {
        val t = pendingDisable ?: return
        if (tag !== t) return
        pendingDisable = null
        autoOff.add(t)
        refreshLabels()
    }

    private fun buildStep(t: MacroTarget, prog: Boolean): Step {
        val startDelay = if (prog) Jitter.delay(t.startDelay, t.startRand)
        else Jitter.delay(Prefs.multiStartDelay, Prefs.multiStartRand)
        val endDelay = if (prog) Jitter.delay(t.endDelay, t.endRand)
        else Jitter.delay(Prefs.multiEndDelay, Prefs.multiEndRand)
        val duration = if (prog) t.duration else Prefs.multiDuration
        val radius = if (prog) t.radius else Prefs.multiRadius
        // Seperti ori: geser yang koordinat akhirnya belum pernah diisi (0, 0) berjalan sebagai ketukan biasa
        val swipe = t.type == TargetType.SWIPE && !(t.x2 == 0 && t.y2 == 0)
        val (x, y) = jitter(t.x, t.y, radius)
        val (x2, y2) = if (swipe) jitter(t.x2, t.y2, radius) else (0f to 0f)
        return Step(
            startDelay = startDelay,
            endDelay = endDelay,
            duration = duration.toLong(),
            swipe = swipe,
            x = x, y = y, x2 = x2, y2 = y2,
            tag = t,
        )
    }

    /** Titik acak di dalam lingkaran berradius [r] piksel. */
    /** Seperti ori: titik acak di dalam kotak (x ± r, y ± r), bukan lingkaran. */
    private fun jitter(x: Int, y: Int, r: Int): Pair<Float, Float> {
        if (r <= 0) return x.toFloat() to y.toFloat()
        return (x + rnd.nextInt(r * 2 + 1) - r).toFloat() to (y + rnd.nextInt(r * 2 + 1) - r).toFloat()
    }
}
