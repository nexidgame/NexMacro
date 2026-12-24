package com.nex.macro.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import com.nex.macro.core.ClickEngine
import com.nex.macro.core.Prefs
import com.nex.macro.core.MacroTarget
import com.nex.macro.overlay.MultiOverlay
import com.nex.macro.overlay.PreviewOverlay
import com.nex.macro.overlay.SingleOverlay

/**
 * Jantung Nex Macro. Layanan aksesibilitas ini:
 *  - mengirim gestur tap/swipe (canPerformGestures),
 *  - menampilkan overlay lewat TYPE_ACCESSIBILITY_OVERLAY (tanpa izin "tampil di atas aplikasi lain"),
 *  - memantau aplikasi di latar depan untuk "Pause On App Change" dan "Auto Start".
 */
class ClickerService : AccessibilityService() {

    companion object {
        const val MODE_SINGLE = "single"
        const val MODE_MULTI = "multi"

        @Volatile
        var instance: ClickerService? = null
            private set
    }

    lateinit var engine: ClickEngine
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var single: SingleOverlay? = null
    private var multi: MultiOverlay? = null
    private var preview: PreviewOverlay? = null

    var foregroundPkg: String? = null
        private set
    private var runPkg: String? = null

    /**
     * True setelah pengguna menekan tombol jeda. Selama true, Auto Start tidak boleh menjalankan
     * klik lagi; hanya tombol mulai (beginRun) atau penutupan overlay yang mengosongkannya.
     */
    @Volatile
    var userPaused = false
        private set
    private var receiverRegistered = false

    /** Layar mati / terkunci -> hentikan (emergency stop). */
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) engine.stop()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Prefs.init(this)
        engine = ClickEngine(this)
        instance = this
        if (!receiverRegistered) {
            ContextCompat.registerReceiver(
                this, screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }
    }

    val overlayShown: Boolean get() = single != null || multi != null

    /** [anchorY] = letak atas bar di layar (mis. tombol Mulai yang ditekan); null = aturan ori (200 + status bar). */
    fun showSingle(anchorY: Int? = null) {
        hideOverlays()
        Prefs.lastMode = MODE_SINGLE
        single = SingleOverlay(this).also {
            it.anchorY = anchorY
            it.show()
        }
    }

    fun showMulti(autoLoad: Boolean = false, configName: String? = null) {
        hideOverlays()
        Prefs.lastMode = MODE_MULTI
        multi = MultiOverlay(this).also { it.show(autoLoad, configName) }
    }

    fun hideOverlays() {
        userPaused = false
        engine.onStopped = null
        engine.onStepStart = null
        engine.onStepEnd = null
        engine.stop()
        single?.hide()
        multi?.hide()
        single = null
        multi = null
    }

    /** Tampilkan target (nomor, posisi) di layar sebagai pratinjau yang tidak bisa disentuh. */
    fun showPreview(items: List<Pair<Int, MacroTarget>>) {
        preview?.hide()
        preview = PreviewOverlay(this).also { it.show(items) }
    }

    fun clearPreview() {
        preview?.hide()
        preview = null
    }

    /** Dipanggil overlay saat mulai menjalankan klik. */
    fun beginRun() {
        runPkg = foregroundPkg
        userPaused = false
    }

    /** Dipanggil overlay saat pengguna menekan jeda: berhenti dan tetap berhenti sampai ▶ ditekan lagi. */
    fun userPause() {
        userPaused = true
        engine.stop()
    }

    // ----------------------------------------------------------------- event

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        // Seperti ori: jeda saat ada perubahan jendela dari aplikasi lain (bila opsi aktif), tanpa pengecualian
        if (pkg != packageName && engine.running && pauseOnChangeEnabled()) engine.stop()
        // Bilah notifikasi yang ditarik turun masuk ke area klik -> jeda (bagian dari Pause On App Change)
        if (pkg == "com.android.systemui") {
            if (engine.running && pauseOnChangeEnabled() &&
                event.className?.toString()?.contains("shade", ignoreCase = true) == true
            ) engine.stop()
            return
        }
        if (pkg == packageName || pkg == "com.android.systemui" || pkg == "android" || isIme(pkg)) return
        if (pkg == foregroundPkg) return
        foregroundPkg = pkg
        onForegroundChanged(pkg)
    }

    private fun pauseOnChangeEnabled(): Boolean =
        if (multi != null) Prefs.multiPauseOnAppChange else Prefs.singlePauseOnAppChange

    private fun isIme(pkg: String): Boolean = runCatching {
        getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == pkg }
    }.getOrDefault(false)

    private fun onForegroundChanged(pkg: String) {
        // Pause On App Change
        if (engine.running) {
            if (pauseOnChangeEnabled() && runPkg != null && runPkg != pkg) engine.stop()
        }
        // Auto Start: tindakan dipilih per aplikasi
        if (pkg in Prefs.autoStartPackages) {
            val auto = Prefs.autoActionOf(pkg)
            if (!overlayShown) {
                when (auto.action) {
                    Prefs.AUTO_SINGLE -> showSingle()
                    Prefs.AUTO_MULTI -> showMulti()
                    Prefs.AUTO_CONFIG -> showMulti(configName = auto.config.takeIf { it.isNotEmpty() })
                    Prefs.AUTO_NONE -> Unit
                    else -> if (Prefs.lastMode == MODE_SINGLE) showSingle() else showMulti(autoLoad = true)
                }
            }
            if (Prefs.autoStartClick && !engine.running && !userPaused) {
                handler.postDelayed({
                    if (foregroundPkg == pkg && !engine.running && !userPaused) {
                        single?.startIfIdle()
                        multi?.startIfIdle()
                    }
                }, 800)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        multi?.onScreenChanged()
        single?.onScreenChanged()
    }

    override fun onInterrupt() {
        engine.stop()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        if (::engine.isInitialized) hideOverlays()
        clearPreview()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenOffReceiver) }
            receiverRegistered = false
        }
        handler.removeCallbacksAndMessages(null)
        instance = null
    }
}
