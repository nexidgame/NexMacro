package com.nex.macro

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.nex.macro.core.ConfigStore
import com.nex.macro.core.MacroTarget
import com.nex.macro.core.StopRule
import com.nex.macro.core.TargetType
import com.nex.macro.databinding.ActivitySettingsBinding
import com.nex.macro.ui.Dialogs
import com.nex.macro.ui.UiKit
import com.nex.macro.ui.applySystemBarsPadding

/**
 * Layar "Edit Action" untuk satu aksi di dalam konfigurasi (dibuka dari ikon pensil pada daftar aksi).
 * Mode Klik: Koordinat. Mode Swipe: Koordinat awal dan akhir. Setiap perubahan langsung tersimpan.
 */
class ActionEditActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_NAME = "name"
        const val EXTRA_INDEX = "index"
    }

    private lateinit var b: ActivitySettingsBinding
    private lateinit var name: String
    private var index = -1
    private var stop = StopRule()
    private val targets = mutableListOf<MacroTarget>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val n = intent.getStringExtra(EXTRA_NAME)
        val i = intent.getIntExtra(EXTRA_INDEX, -1)
        val cfg = n?.let { ConfigStore.load(this, it) }
        if (n == null || cfg == null || i !in cfg.targets.indices) {
            finish()
            return
        }
        name = n
        index = i
        stop = cfg.stop
        targets.addAll(cfg.targets)

        b = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarsPadding()
        b.toolbar.setTitle(R.string.action_edit_title)
        b.toolbar.setNavigationOnClickListener { finish() }
        build()
    }

    private fun persist() {
        ConfigStore.save(this, name, targets, stop)
    }

    private fun header(res: Int) = UiKit.header(this, getString(res) + ":")

    private fun coordText(x: Int, y: Int) = getString(R.string.val_coords_fmt, x, y)

    private fun repeatText(v: Int) =
        if (v <= 0) getString(R.string.val_no_repeat) else getString(R.string.val_repeat_fmt, v)

    private fun disableText(v: Int) =
        if (v <= 0) getString(R.string.val_no_disable) else getString(R.string.val_disable_after_fmt, v)

    /** Menyusun ulang seluruh layar (dipanggil saat tipe aksi berubah). */
    private fun build() {
        val t = targets[index]
        val swipe = t.type == TargetType.SWIPE
        val c = b.container
        c.removeAllViews()

        c.addView(header(R.string.sec_basic))

        // Tipe aksi
        val rType = UiKit.row(
            this, getString(R.string.action_type),
            getString(if (swipe) R.string.type_swipe else R.string.type_click),
        ) {}
        rType.view.setOnClickListener {
            Dialogs.choice(
                this, false, getString(R.string.action_type), getString(R.string.msg_action_type),
                listOf(getString(R.string.type_click), getString(R.string.type_swipe)),
                if (swipe) 1 else 0,
            ) { sel ->
                val newType = if (sel == 1) TargetType.SWIPE else TargetType.CLICK
                if (newType != t.type) {
                    t.type = newType
                    persist()
                    build()
                }
            }
        }
        c.addView(rType.view)

        // Koordinat
        if (!swipe) {
            val r = UiKit.row(this, getString(R.string.coordinates), coordText(t.x, t.y)) {}
            r.view.setOnClickListener {
                Dialogs.coords(
                    this, false, getString(R.string.coordinates), getString(R.string.msg_coords_click), t.x, t.y,
                ) { x, y ->
                    t.x = x; t.y = y; persist(); r.setValue(coordText(x, y))
                }
            }
            c.addView(r.view)
        } else {
            val rs = UiKit.row(this, getString(R.string.start_coordinates), coordText(t.x, t.y)) {}
            rs.view.setOnClickListener {
                Dialogs.coords(
                    this, false, getString(R.string.start_coordinates), getString(R.string.msg_coords_start), t.x, t.y,
                ) { x, y ->
                    t.x = x; t.y = y; persist(); rs.setValue(coordText(x, y))
                }
            }
            val re = UiKit.row(this, getString(R.string.end_coordinates), coordText(t.x2, t.y2)) {}
            re.view.setOnClickListener {
                Dialogs.coords(
                    this, false, getString(R.string.end_coordinates), getString(R.string.msg_coords_end), t.x2, t.y2,
                ) { x, y ->
                    t.x2 = x; t.y2 = y; persist(); re.setValue(coordText(x, y))
                }
            }
            c.addView(rs.view)
            c.addView(re.view)
        }

        // Jeda awal / akhir (+ pengacakan)
        val rStart = UiKit.row(this, getString(R.string.s_start_delay), UiKit.ms(this, t.startDelay)) {}
        rStart.view.setOnClickListener {
            Dialogs.delayRandom(
                this, false, getString(R.string.s_start_delay), getString(R.string.msg_delay_before_this),
                getString(R.string.msg_delay_between),
                { t.startDelay }, { t.startDelay = it }, { t.startRand }, { t.startRand = it },
            ) { persist(); rStart.setValue(UiKit.ms(this, t.startDelay)) }
        }
        val rEnd = UiKit.row(this, getString(R.string.s_end_delay), UiKit.ms(this, t.endDelay)) {}
        rEnd.view.setOnClickListener {
            Dialogs.delayRandom(
                this, false, getString(R.string.s_end_delay), getString(R.string.msg_delay_after_this),
                getString(R.string.msg_delay_between),
                { t.endDelay }, { t.endDelay = it }, { t.endRand }, { t.endRand = it },
            ) { persist(); rEnd.setValue(UiKit.ms(this, t.endDelay)) }
        }
        val rDur = UiKit.row(this, getString(R.string.s_duration), UiKit.ms(this, t.duration)) {}
        rDur.view.setOnClickListener {
            val msg = getString(if (swipe) R.string.msg_target_duration_swipe else R.string.msg_target_duration_click)
            Dialogs.unitNumber(this, false, getString(R.string.s_duration), msg, t.duration, Dialogs.MAX_DURATION) { v ->
                t.duration = v; persist(); rDur.setValue(UiKit.ms(this, v))
            }
        }
        c.addView(rStart.view)
        c.addView(rEnd.view)
        c.addView(rDur.view)

        // Lanjutan
        c.addView(header(R.string.sec_advanced))
        val rRepeat = UiKit.row(this, getString(R.string.s_repeat), repeatText(t.repeat)) {}
        rRepeat.view.setOnClickListener {
            Dialogs.number(
                this, false, getString(R.string.s_repeat), getString(R.string.msg_repeat), t.repeat, 0, 100_000,
            ) { v -> t.repeat = v; persist(); rRepeat.setValue(repeatText(v)) }
        }
        val rDisable = UiKit.row(this, getString(R.string.s_disable_after), disableText(t.disableAfter)) {}
        rDisable.view.setOnClickListener {
            Dialogs.number(
                this, false, getString(R.string.s_disable_after), getString(R.string.msg_disable_after),
                t.disableAfter, 0, 10_000_000,
            ) { v -> t.disableAfter = v; persist(); rDisable.setValue(disableText(v)) }
        }
        c.addView(rRepeat.view)
        c.addView(rDisable.view)

        // Pengacakan
        c.addView(header(R.string.sec_randomization))
        val rRadius = UiKit.row(this, getString(R.string.s_radius), UiKit.px(this, t.radius)) {}
        rRadius.view.setOnClickListener {
            Dialogs.number(
                this, false, getString(R.string.s_radius), getString(R.string.msg_radius), t.radius, 0, 500,
            ) { v -> t.radius = v; persist(); rRadius.setValue(UiKit.px(this, v)) }
        }
        c.addView(rRadius.view)
    }
}
