package com.nex.macro

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.nex.macro.core.Prefs
import com.nex.macro.core.StopRule
import com.nex.macro.databinding.ActivitySettingsBinding
import com.nex.macro.service.ClickerService
import com.nex.macro.ui.Dialogs
import com.nex.macro.ui.UiKit
import com.nex.macro.ui.applySystemBarsPadding

/** Pengaturan mode tunggal & multi target (dibangun programatik agar mudah dirawat). */
class SettingsActivity : AppCompatActivity() {

    private lateinit var b: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarsPadding()
        b.toolbar.setNavigationOnClickListener { finish() }

        if (intent.getStringExtra(MainActivity.EXTRA_MODE) == ClickerService.MODE_SINGLE) {
            b.toolbar.setTitle(R.string.settings_title_single)
            buildSingle()
        } else {
            b.toolbar.setTitle(R.string.settings_title_multi)
            buildMulti()
        }
    }

    /** Baris waktu (satuan ms/detik/menit) tanpa pengacakan, mis. Durasi Klik. */
    private fun timeRow(
        title: Int, message: Int, value: () -> Int, max: Int, set: (Int) -> Unit,
    ): UiKit.SettingRow {
        val row = UiKit.row(this, getString(title), UiKit.ms(this, value())) {}
        row.view.setOnClickListener {
            Dialogs.unitNumber(this, false, getString(title), getString(message), value(), max) { v ->
                set(v)
                row.setValue(UiKit.ms(this, v))
            }
        }
        return row
    }

    /** Baris jeda: membuka dialog berisi Delay + Randomization Range. */
    private fun delayRow(
        title: Int, message: Int?, innerMessage: Int,
        delay: () -> Int, setDelay: (Int) -> Unit,
        rand: () -> Int, setRand: (Int) -> Unit,
    ): UiKit.SettingRow {
        val row = UiKit.row(this, getString(title), UiKit.ms(this, delay())) {}
        row.view.setOnClickListener {
            Dialogs.delayRandom(
                this, false, getString(title), message?.let { getString(it) }, getString(innerMessage),
                delay, setDelay, rand, setRand,
            ) { row.setValue(UiKit.ms(this, delay())) }
        }
        return row
    }

    private fun radiusRow(): UiKit.SettingRow {
        val row = UiKit.row(this, getString(R.string.s_radius), UiKit.px(this, Prefs.multiRadius)) {}
        row.view.setOnClickListener {
            Dialogs.number(
                this, false, getString(R.string.s_radius), getString(R.string.msg_radius),
                Prefs.multiRadius, 0, 500,
            ) { v ->
                Prefs.multiRadius = v
                row.setValue(UiKit.px(this, v))
            }
        }
        return row
    }

    private fun stopRow(get: () -> StopRule, set: (StopRule) -> Unit): UiKit.SettingRow {
        val row = UiKit.row(this, getString(R.string.s_stop_after), UiKit.stopText(this, get())) {}
        row.view.setOnClickListener {
            Dialogs.stopRule(this, false, get()) { r ->
                set(r)
                row.setValue(UiKit.stopText(this, r))
            }
        }
        return row
    }

    /** Baris kotak centang: ketuk kotak = ubah langsung, ketuk baris = penjelasan + Nonaktifkan/Aktifkan. */
    private fun checkRow(title: Int, message: Int, get: () -> Boolean, set: (Boolean) -> Unit): View {
        lateinit var row: UiKit.CheckRow
        row = UiKit.checkRow(this, getString(title), get(), { set(it) }) {
            Dialogs.checkInfo(this, false, getString(title), getString(message)) { on ->
                set(on)
                row.render(on)
            }
        }
        return row.view
    }

    private fun buildSingle() {
        val c = b.container
        c.addView(UiKit.header(this, getString(R.string.sec_settings)))
        c.addView(
            delayRow(
                R.string.s_time_between, null, R.string.msg_delay_between,
                { Prefs.singleInterval }, { Prefs.singleInterval = it },
                { Prefs.singleIntervalRand }, { Prefs.singleIntervalRand = it },
            ).view
        )
        c.addView(
            timeRow(
                R.string.s_click_duration, R.string.msg_click_duration,
                { Prefs.singleDuration }, Dialogs.MAX_DURATION, { Prefs.singleDuration = it },
            ).view
        )
        c.addView(stopRow({ Prefs.singleStop }, { Prefs.singleStop = it }).view)
        c.addView(
            checkRow(
                R.string.s_pause_app, R.string.msg_pause_app,
                { Prefs.singlePauseOnAppChange }, { Prefs.singlePauseOnAppChange = it },
            )
        )
        c.addView(speedWarning())
    }

    private fun buildMulti() {
        val c = b.container
        c.addView(UiKit.header(this, getString(R.string.sec_default)))
        c.addView(
            delayRow(
                R.string.s_start_delay, R.string.msg_start_default, R.string.msg_delay_before_this,
                { Prefs.multiStartDelay }, { Prefs.multiStartDelay = it },
                { Prefs.multiStartRand }, { Prefs.multiStartRand = it },
            ).view
        )
        c.addView(
            delayRow(
                R.string.s_end_delay, R.string.msg_end_default, R.string.msg_delay_after_this,
                { Prefs.multiEndDelay }, { Prefs.multiEndDelay = it },
                { Prefs.multiEndRand }, { Prefs.multiEndRand = it },
            ).view
        )
        c.addView(
            timeRow(
                R.string.s_swipe_duration, R.string.msg_default_duration,
                { Prefs.multiDuration }, Dialogs.MAX_DURATION, { Prefs.multiDuration = it },
            ).view
        )
        c.addView(stopRow({ Prefs.multiStop }, { Prefs.multiStop = it }).view)

        c.addView(UiKit.header(this, getString(R.string.sec_randomization)))
        c.addView(radiusRow().view)

        c.addView(UiKit.header(this, getString(R.string.sec_advanced)))
        c.addView(
            checkRow(
                R.string.s_show_active, R.string.msg_show_active,
                { Prefs.multiShowActive }, { Prefs.multiShowActive = it },
            )
        )
        c.addView(
            checkRow(
                R.string.s_programmability, R.string.msg_programmability,
                { Prefs.multiProgrammability }, { Prefs.multiProgrammability = it },
            )
        )
        c.addView(
            checkRow(
                R.string.s_pause_app, R.string.msg_pause_app,
                { Prefs.multiPauseOnAppChange }, { Prefs.multiPauseOnAppChange = it },
            )
        )

        val manage = MaterialButton(this).apply {
            setText(R.string.s_manage)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(this@SettingsActivity, 52)
            ).also {
                val m = UiKit.dp(this@SettingsActivity, 16)
                it.setMargins(m, m, m, 0)
            }
            setOnClickListener {
                startActivity(android.content.Intent(this@SettingsActivity, ConfigListActivity::class.java))
            }
        }
        c.addView(manage)
        c.addView(speedWarning())
    }

    private fun speedWarning() = android.widget.TextView(this).apply {
        text = getString(R.string.speed_warning)
        setTextColor(androidx.core.content.ContextCompat.getColor(this@SettingsActivity, R.color.on_surface_variant))
        textSize = 12f
        setPadding(UiKit.dp(context, 16), UiKit.dp(context, 16), UiKit.dp(context, 16), UiKit.dp(context, 8))
    }
}
