package com.nex.macro.ui

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.materialswitch.MaterialSwitch
import com.nex.macro.R

/** Pembantu UI programatik agar tampilan baris pengaturan konsisten (activity & dialog overlay). */
object UiKit {

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    private fun c(ctx: Context, res: Int) = ContextCompat.getColor(ctx, res)

    class SettingRow(val view: View, private val valueView: TextView) {
        fun setValue(text: String) {
            valueView.text = text
        }
    }

    fun header(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        setTextColor(c(ctx, R.color.secondary))
        textSize = 13f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(dp(ctx, 16), dp(ctx, 20), dp(ctx, 16), dp(ctx, 4))
    }

    fun row(ctx: Context, title: String, value: String, onClick: () -> Unit): SettingRow {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 12))
            val tv = TypedValue()
            ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val t = TextView(ctx).apply {
            text = title
            setTextColor(c(ctx, R.color.on_surface))
            textSize = 16f
        }
        val v = TextView(ctx).apply {
            text = value
            setTextColor(c(ctx, R.color.on_surface_variant))
            textSize = 13f
        }
        root.addView(t)
        root.addView(v)
        return SettingRow(root, v)
    }

    fun switchRow(ctx: Context, title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 10))
            val tv = TypedValue()
            ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
            isClickable = true
            isFocusable = true
        }
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(ctx).apply {
            text = title
            setTextColor(c(ctx, R.color.on_surface))
            textSize = 16f
        })
        col.addView(TextView(ctx).apply {
            text = desc
            setTextColor(c(ctx, R.color.on_surface_variant))
            textSize = 13f
        })
        val sw = MaterialSwitch(ctx).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, isOn -> onChange(isOn) }
        }
        root.addView(col)
        root.addView(sw)
        root.setOnClickListener { sw.toggle() }
        return root
    }

    /** Tampilkan waktu dengan satuan terbaik: milidetik, detik, atau menit (kelipatan penuh). */
    fun ms(ctx: Context, v: Int): String = when {
        v > 0 && v % 60_000 == 0 -> ctx.getString(R.string.val_minutes, v / 60_000)
        v > 0 && v % 1_000 == 0 -> ctx.getString(R.string.val_seconds, v / 1_000)
        else -> ctx.getString(R.string.val_ms, v)
    }

    /** Jam untuk tampilan: 12 jam (12:00 PM) kecuali perangkat memakai format 24 jam. */
    fun timeText(ctx: Context, hour: Int, minute: Int): String =
        if (android.text.format.DateFormat.is24HourFormat(ctx)) {
            String.format(java.util.Locale.US, "%02d:%02d", hour, minute)
        } else {
            String.format(
                java.util.Locale.US, "%d:%02d %s",
                if (hour % 12 == 0) 12 else hour % 12, minute, if (hour < 12) "AM" else "PM",
            )
        }
    fun px(ctx: Context, v: Int): String = ctx.getString(R.string.val_px, v)
    fun onOff(ctx: Context, on: Boolean): String =
        ctx.getString(if (on) R.string.val_enabled else R.string.val_disabled)

    fun stopText(ctx: Context, rule: com.nex.macro.core.StopRule): String = when (rule.mode) {
        com.nex.macro.core.StopRule.DURATION ->
            ctx.getString(R.string.val_stop_after_fmt, ms(ctx, rule.durationMs))
        com.nex.macro.core.StopRule.AT_TIME ->
            ctx.getString(R.string.val_stop_after_fmt, timeText(ctx, rule.hour, rule.minute))
        com.nex.macro.core.StopRule.RUN_COUNT ->
            ctx.getString(R.string.val_stop_after_fmt, ctx.getString(R.string.val_runs, rule.runs))
        else -> ctx.getString(R.string.val_infinite)
    }

    /** Baris dengan kotak centang di kanan (ketuk baris = buka penjelasan, ketuk kotak = ubah langsung). */
    class CheckRow(val view: View, private val sub: TextView, private val box: MaterialCheckBox, private val ctx: Context) {
        internal var silent = false

        fun render(on: Boolean) {
            silent = true
            box.isChecked = on
            silent = false
            sub.text = onOff(ctx, on)
        }
    }

    fun checkRow(
        ctx: Context, title: String, checked: Boolean,
        onToggle: (Boolean) -> Unit, onOpen: () -> Unit,
    ): CheckRow {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 10))
            val tv = TypedValue()
            ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
            isClickable = true
            isFocusable = true
            setOnClickListener { onOpen() }
        }
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(ctx).apply {
            text = title
            setTextColor(c(ctx, R.color.on_surface))
            textSize = 16f
        })
        val sub = TextView(ctx).apply {
            setTextColor(c(ctx, R.color.on_surface_variant))
            textSize = 13f
        }
        col.addView(sub)
        val box = MaterialCheckBox(ctx)
        root.addView(col)
        root.addView(box)
        val row = CheckRow(root, sub, box, ctx)
        row.render(checked)
        box.setOnCheckedChangeListener { _, isOn ->
            if (!row.silent) {
                row.render(isOn)
                onToggle(isOn)
            }
        }
        return row
    }
}

/** Tambahkan padding sebesar system bar (edge-to-edge, wajib untuk targetSdk 35+). */
fun View.applySystemBarsPadding() {
    val l = paddingLeft
    val t = paddingTop
    val r = paddingRight
    val b = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        v.updatePadding(left = l + bars.left, top = t + bars.top, right = r + bars.right, bottom = b + bars.bottom)
        insets
    }
    ViewCompat.requestApplyInsets(this)
}
