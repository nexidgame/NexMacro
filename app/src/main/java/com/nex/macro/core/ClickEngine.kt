package com.nex.macro.core

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.os.PowerManager
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager

/**
 * Mesin eksekusi: mengambil [Step] dari sebuah sumber, menunggu jeda awal,
 * mengirim gestur (tap / swipe) lewat AccessibilityService, menunggu jeda akhir, lalu mengulang.
 * Semua dijalankan di main thread.
 */
class ClickEngine(private val service: AccessibilityService) {

    private val handler = Handler(Looper.getMainLooper())

    var running = false
        private set

    var onStepStart: ((Any?) -> Unit)? = null
    var onStepEnd: ((Any?) -> Unit)? = null
    var onStopped: (() -> Unit)? = null

    private var token = 0
    private var executed = 0
    private var startedAt = 0L
    private var deadline = 0L
    private var stopCount = -1
    private var stopMillis = 0L
    private var stopAtMillis = 0L
    private var source: (() -> Step?)? = null

    /**
     * @param stopCount -1 = tanpa batas (jumlah eksekusi); 0 = langsung berhenti.
     * @param stopMillis -1 = tanpa batas (lama berjalan, milidetik); 0 = langsung berhenti.
     * @param stopAtMillis 0 = tanpa batas (waktu henti absolut, epoch ms).
     */
    fun start(stopCount: Int, stopMillis: Long, stopAtMillis: Long = 0L, source: () -> Step?) {
        if (running) return
        this.stopCount = stopCount
        this.stopMillis = stopMillis
        this.stopAtMillis = stopAtMillis
        this.source = source
        executed = 0
        startedAt = System.currentTimeMillis()
        // Seperti ori: batas lama berjalan = jam dinding saat mulai + durasi, dicek sebelum tiap langkah
        deadline = if (stopMillis >= 0) startedAt + stopMillis else 0L
        running = true
        token++
        loop(token)
    }

    fun stop() {
        if (!running) return
        running = false
        token++
        handler.removeCallbacksAndMessages(null)
        source = null
        onStopped?.invoke()
    }

    /** Seperti ori: berhenti bila layar mati atau terkunci (keyguard). */
    private fun deviceBlocked(): Boolean {
        val pm = service.getSystemService(PowerManager::class.java)
        val km = service.getSystemService(KeyguardManager::class.java)
        return (pm != null && !pm.isInteractive) || (km != null && km.isKeyguardLocked)
    }

    private fun limitReached(): Boolean {
        if (stopCount >= 0 && executed >= stopCount) return true
        // Seperti ori: lanjut selama batas >= sekarang, berhenti begitu sekarang melewati batas
        if (deadline > 0 && System.currentTimeMillis() > deadline) return true
        if (stopAtMillis > 0 && System.currentTimeMillis() > stopAtMillis) return true
        return false
    }

    private fun loop(myToken: Int) {
        if (!running || myToken != token) return
        if (limitReached()) {
            stop(); return
        }
        if (deviceBlocked()) {
            stop(); return
        }
        val step = source?.invoke()
        if (step == null) {
            stop(); return
        }
        handler.postDelayed({
            if (!running || myToken != token) return@postDelayed
            if (deviceBlocked()) {
                stop(); return@postDelayed
            }
            onStepStart?.invoke(step.tag)
            dispatch(step) {
                if (running && myToken == token) {
                    executed++
                    onStepEnd?.invoke(step.tag)
                    handler.postDelayed({ loop(myToken) }, step.endDelay.coerceAtLeast(0))
                }
            }
        }, step.startDelay.coerceAtLeast(0))
    }

    private fun dispatch(step: Step, done: () -> Unit) {
        val bounds = service.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
        val maxX = (bounds.width() - 1).toFloat()
        val maxY = (bounds.height() - 1).toFloat()

        val path = Path().apply {
            moveTo(step.x.coerceIn(1f, maxX), step.y.coerceIn(1f, maxY))
            // Seperti ori: ketukan = garis dengan titik awal dan akhir sama
            if (step.swipe) lineTo(step.x2.coerceIn(1f, maxX), step.y2.coerceIn(1f, maxY))
            else lineTo(step.x.coerceIn(1f, maxX), step.y.coerceIn(1f, maxY))
        }
        val duration = step.duration.coerceIn(1L, GestureDescription.getMaxGestureDuration())
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, duration))
            .build()

        val accepted = service.dispatchGesture(
            gesture,
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) = done()
                override fun onCancelled(gestureDescription: GestureDescription?) = done()
            },
            handler,
        )
        if (!accepted) handler.postDelayed({ done() }, 50)
    }
}
