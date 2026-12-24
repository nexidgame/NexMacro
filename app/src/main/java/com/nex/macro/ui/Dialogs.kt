package com.nex.macro.ui

import android.app.Dialog
import android.app.TimePickerDialog
import android.content.Context
import android.text.InputType
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.nex.macro.R
import com.nex.macro.core.StopRule

/**
 * Dialog yang bisa ditampilkan dari Activity biasa maupun dari overlay AccessibilityService
 * (overlay = true -> window bertipe TYPE_ACCESSIBILITY_OVERLAY, tanpa izin tambahan).
 */
object Dialogs {

    /** Batas jeda (24 jam) dan durasi klik/geser (60 detik), dalam milidetik. */
    const val MAX_DELAY = 86_400_000
    const val MAX_DURATION = 60_000

    /** @param input true bila dialog berisi kolom ketik (keyboard dimunculkan otomatis). */
    fun show(d: Dialog, overlay: Boolean, input: Boolean = true) {
        if (overlay) d.window?.setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
        val ime = if (input) WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE else 0
        d.window?.setSoftInputMode(ime or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        d.show()
    }

    private fun inputBox(ctx: Context, hint: String, value: String, numeric: Boolean): Pair<TextInputLayout, EditText> {
        val til = TextInputLayout(ctx).apply { if (hint.isNotEmpty()) this.hint = hint }
        val et = TextInputEditText(til.context).apply {
            inputType = if (numeric) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
            setText(value)
            setSelectAllOnFocus(true)
        }
        til.addView(et)
        return til to et
    }

    private fun wrap(ctx: Context, vararg children: android.view.View): FrameLayout {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val p = UiKit.dp(ctx, 24)
            setPadding(p, UiKit.dp(ctx, 8), p, 0)
        }
        children.forEach { box.addView(it) }
        return FrameLayout(ctx).apply { addView(box) }
    }

    private fun body(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        setTextColor(ContextCompat.getColor(ctx, R.color.on_surface_variant))
        textSize = 14f
        setPadding(0, 0, 0, UiKit.dp(ctx, 12))
    }

    /** Dialog angka bulat dengan penjelasan di atasnya. */
    fun number(
        ctx: Context, overlay: Boolean, title: String, message: String?,
        current: Int, min: Int, max: Int, onOk: (Int) -> Unit,
    ) {
        val (til, et) = inputBox(ctx, "", current.toString(), true)
        val views = mutableListOf<android.view.View>()
        if (!message.isNullOrEmpty()) views.add(body(ctx, message))
        views.add(til)
        val d = MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(wrap(ctx, *views.toTypedArray()))
            .setPositiveButton(R.string.save) { _, _ ->
                val v = et.text.toString().toLongOrNull() ?: min.toLong()
                onOk(v.coerceIn(min.toLong(), max.toLong()).toInt())
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
        show(d, overlay)
    }

    private val unitFactors = longArrayOf(1L, 1_000L, 60_000L)

    /** Membaca angka sesuai format bahasa perangkat, persis seperti ori; salah format = 0. */
    private fun parseLocalized(text: String): Float {
        val str = if (text.isEmpty()) "0" else text
        return try {
            val nf = java.text.NumberFormat.getNumberInstance(java.util.Locale.getDefault())
            val pos = java.text.ParsePosition(0)
            val n = nf.parse(str, pos)
            if (n != null && pos.index == str.length) n.toFloat() else 0f
        } catch (e: Exception) {
            0f
        }
    }

    /** Dialog waktu: angka + satuan (milidetik / detik / menit). Hasil selalu dalam milidetik. */
    fun unitNumber(
        ctx: Context, overlay: Boolean, title: String, message: String?,
        currentMs: Int, maxMs: Int, onOk: (Int) -> Unit,
    ) {
        val idx = when {
            currentMs > 0 && currentMs % 60_000 == 0 -> 2
            currentMs > 0 && currentMs % 1_000 == 0 -> 1
            else -> 0
        }
        val (til, et) = inputBox(ctx, "", (currentMs / unitFactors[idx]).toString(), true)
        // Seperti ori: kolom waktu menerima desimal (angka, titik, koma)
        et.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        et.filters = arrayOf(android.text.InputFilter { src, _, _, _, _, _ -> if (src.all { it in "0123456789.," }) null else "" })
        val labels = listOf(
            ctx.getString(R.string.unit_ms), ctx.getString(R.string.unit_sec), ctx.getString(R.string.unit_min),
        )
        val spinner = Spinner(ctx, Spinner.MODE_DROPDOWN).apply {
            adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, labels)
            setSelection(idx)
        }
        til.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(til)
            addView(spinner)
        }
        val views = mutableListOf<android.view.View>()
        if (!message.isNullOrEmpty()) views.add(body(ctx, message))
        views.add(row)
        val d = MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(wrap(ctx, *views.toTypedArray()))
            .setPositiveButton(R.string.save) { _, _ ->
                val value = parseLocalized(et.text.toString())
                // Seperti ori: perkalian float lalu dibulatkan ke bawah
                val ms = (value * unitFactors[spinner.selectedItemPosition.coerceIn(0, 2)].toFloat()).toLong()
                onOk(ms.coerceIn(0L, maxMs.toLong()).toInt())
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
        show(d, overlay)
    }

    /**
     * Dialog "jeda" berisi dua baris: Delay dan Randomization Range.
     * [onChanged] dipanggil setiap nilai disimpan agar baris pemanggil ikut diperbarui.
     */
    fun delayRandom(
        ctx: Context, overlay: Boolean, title: String, message: String?, innerMessage: String,
        getDelay: () -> Int, setDelay: (Int) -> Unit,
        getRand: () -> Int, setRand: (Int) -> Unit,
        onChanged: () -> Unit,
    ) {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(ctx, 8), 0, UiKit.dp(ctx, 8), 0)
        }
        if (!message.isNullOrEmpty()) {
            box.addView(body(ctx, message).also {
                it.setPadding(UiKit.dp(ctx, 16), 0, UiKit.dp(ctx, 16), UiKit.dp(ctx, 4))
            })
        }
        val rDelay = UiKit.row(ctx, ctx.getString(R.string.lbl_delay), UiKit.ms(ctx, getDelay())) {}
        val rRand = UiKit.row(ctx, ctx.getString(R.string.lbl_rand_range), UiKit.ms(ctx, getRand())) {}
        rDelay.view.setOnClickListener {
            unitNumber(ctx, overlay, ctx.getString(R.string.lbl_delay), innerMessage, getDelay(), MAX_DELAY) { v ->
                setDelay(v); rDelay.setValue(UiKit.ms(ctx, v)); onChanged()
            }
        }
        rRand.view.setOnClickListener {
            unitNumber(
                ctx, overlay, ctx.getString(R.string.lbl_rand_range), ctx.getString(R.string.msg_rand_range),
                getRand(), MAX_DELAY,
            ) { v ->
                setRand(v); rRand.setValue(UiKit.ms(ctx, v)); onChanged()
            }
        }
        box.addView(UiKit.header(ctx, ctx.getString(R.string.sec_delay)))
        box.addView(rDelay.view)
        box.addView(UiKit.header(ctx, ctx.getString(R.string.sec_randomization)))
        box.addView(rRand.view)

        val d = MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(ScrollView(ctx).apply { addView(box) })
            .setPositiveButton(R.string.close, null)
            .create()
        show(d, overlay, input = false)
    }

    /** Dialog dua kolom X dan Y (koordinat layar). */
    fun coords(
        ctx: Context, overlay: Boolean, title: String, message: String,
        x: Int, y: Int, onOk: (Int, Int) -> Unit,
    ) {
        fun field(label: String, v: Int): Pair<LinearLayout, EditText> {
            val tv = TextView(ctx).apply {
                text = label
                setTextColor(ContextCompat.getColor(ctx, R.color.on_surface_variant))
                textSize = 14f
                setPadding(0, 0, UiKit.dp(ctx, 8), 0)
            }
            val et = AppCompatEditText(ctx).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(v.toString())
                setSelectAllOnFocus(true)
                minEms = 3
            }
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(tv)
                addView(et)
            }
            return row to et
        }
        val (rowX, etX) = field(ctx.getString(R.string.lbl_x), x)
        val (rowY, etY) = field(ctx.getString(R.string.lbl_y), y)
        val both = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(rowX)
            addView(rowY)
        }
        val d = MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(wrap(ctx, body(ctx, message), both))
            .setPositiveButton(R.string.save) { _, _ ->
                val nx = (etX.text.toString().toIntOrNull() ?: 0).coerceIn(0, 10_000)
                val ny = (etY.text.toString().toIntOrNull() ?: 0).coerceIn(0, 10_000)
                onOk(nx, ny)
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
        show(d, overlay)
    }

    /** Pilihan tunggal (radio di kanan) dengan tombol Batal / Simpan. */
    fun choice(
        ctx: Context, overlay: Boolean, title: String, message: String?,
        labels: List<String>, selected: Int, onOk: (Int) -> Unit,
    ) {
        var sel = selected
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val radios = mutableListOf<MaterialRadioButton>()
        fun refresh() = radios.forEachIndexed { i, r -> r.isChecked = i == sel }
        labels.forEachIndexed { i, label ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, UiKit.dp(ctx, 6), 0, UiKit.dp(ctx, 6))
                isClickable = true
                isFocusable = true
            }
            row.addView(TextView(ctx).apply {
                text = label
                setTextColor(ContextCompat.getColor(ctx, R.color.on_surface))
                textSize = 16f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val radio = MaterialRadioButton(ctx).apply {
                isClickable = false
                isFocusable = false
            }
            radios.add(radio)
            row.addView(radio)
            row.setOnClickListener { sel = i; refresh() }
            box.addView(row)
        }
        refresh()
        val views = mutableListOf<android.view.View>()
        if (!message.isNullOrEmpty()) views.add(body(ctx, message))
        views.add(box)
        val d = MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(wrap(ctx, *views.toTypedArray()))
            .setPositiveButton(R.string.save) { _, _ -> onOk(sel) }
            .setNegativeButton(R.string.cancel, null)
            .create()
        show(d, overlay, input = false)
    }

    /** Penjelasan sebuah opsi dengan tombol Tutup / Nonaktifkan / Aktifkan. */
    fun checkInfo(ctx: Context, overlay: Boolean, title: String, message: String, onSet: (Boolean) -> Unit) {
        val d = MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setMessage(message)
            .setNeutralButton(R.string.close, null)
            .setNegativeButton(R.string.btn_do_disable) { _, _ -> onSet(false) }
            .setPositiveButton(R.string.btn_do_enable) { _, _ -> onSet(true) }
            .create()
        show(d, overlay, input = false)
    }

    /** Dialog "Stop After" dengan 4 pemicu (radio). Perubahan langsung dilaporkan lewat [onChange]. */
    fun stopRule(ctx: Context, overlay: Boolean, initial: StopRule, onChange: (StopRule) -> Unit) {
        val rule = initial.copy()
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(ctx, 8), 0, UiKit.dp(ctx, 8), 0)
        }
        box.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.stop_desc)
            setTextColor(ContextCompat.getColor(ctx, R.color.on_surface_variant))
            textSize = 14f
            setPadding(UiKit.dp(ctx, 16), 0, UiKit.dp(ctx, 16), UiKit.dp(ctx, 8))
        })

        val radios = mutableMapOf<Int, MaterialRadioButton>()
        val subs = mutableMapOf<Int, TextView>()

        fun valueText(mode: Int): String = when (mode) {
            StopRule.DURATION -> UiKit.ms(ctx, rule.durationMs)
            StopRule.AT_TIME -> UiKit.timeText(ctx, rule.hour, rule.minute)
            StopRule.RUN_COUNT -> ctx.getString(R.string.val_runs, rule.runs)
            else -> ctx.getString(R.string.val_infinite)
        }

        fun refresh() {
            radios.forEach { (m, r) -> r.isChecked = rule.mode == m }
            subs.forEach { (m, t) -> t.text = valueText(m) }
        }

        fun edit(mode: Int) {
            when (mode) {
                StopRule.DURATION -> unitNumber(
                    ctx, overlay, ctx.getString(R.string.stop_duration), ctx.getString(R.string.msg_stop_duration),
                    rule.durationMs, 604_800_000,
                ) { rule.durationMs = it; refresh(); onChange(rule.copy()) }

                StopRule.RUN_COUNT -> number(
                    ctx, overlay, ctx.getString(R.string.stop_runs), ctx.getString(R.string.msg_stop_runs),
                    rule.runs, 0, 10_000_000,
                ) { rule.runs = it; refresh(); onChange(rule.copy()) }

                StopRule.AT_TIME -> {
                    val d = TimePickerDialog(
                        ctx,
                        { _, h, m -> rule.hour = h; rule.minute = m; refresh(); onChange(rule.copy()) },
                        rule.hour, rule.minute, DateFormat.is24HourFormat(ctx),
                    )
                    show(d, overlay, input = false)
                }
            }
        }

        val options = listOf(
            StopRule.INDEFINITE to R.string.stop_indefinite,
            StopRule.DURATION to R.string.stop_duration,
            StopRule.AT_TIME to R.string.stop_at_time,
            StopRule.RUN_COUNT to R.string.stop_runs,
        )
        for ((mode, titleRes) in options) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 10), UiKit.dp(ctx, 16), UiKit.dp(ctx, 10))
                val tv = TypedValue()
                ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                setBackgroundResource(tv.resourceId)
                isClickable = true
                isFocusable = true
            }
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(ctx).apply {
                text = ctx.getString(titleRes)
                setTextColor(ContextCompat.getColor(ctx, R.color.on_surface))
                textSize = 16f
            })
            val sub = TextView(ctx).apply {
                setTextColor(ContextCompat.getColor(ctx, R.color.on_surface_variant))
                textSize = 13f
            }
            col.addView(sub)
            val radio = MaterialRadioButton(ctx)
            radios[mode] = radio
            subs[mode] = sub
            row.addView(col)
            row.addView(radio)
            // Seperti ori: radio hanya memilih jenis berhenti; mengetuk baris nilai hanya mengubah angkanya
            radio.setOnClickListener {
                rule.mode = mode
                refresh()
                onChange(rule.copy())
            }
            if (mode != StopRule.INDEFINITE) {
                row.setOnClickListener { edit(mode) }
            } else {
                row.isClickable = false
                row.isFocusable = false
            }
            box.addView(row)
        }
        refresh()

        val d = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.s_stop_after)
            .setView(ScrollView(ctx).apply { addView(box) })
            .setPositiveButton(R.string.close, null)
            .create()
        show(d, overlay, input = false)
    }

    fun text(
        ctx: Context, overlay: Boolean, title: String,
        initial: String = "", positive: Int = R.string.save, negative: Int = R.string.cancel,
        onOk: (String) -> Unit,
    ) {
        val (til, et) = inputBox(ctx, "", initial, false)
        val d = MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(wrap(ctx, til))
            .setPositiveButton(positive) { _, _ ->
                val v = et.text.toString().trim()
                if (v.isNotEmpty()) onOk(v)
            }
            .setNegativeButton(negative, null)
            .create()
        show(d, overlay)
    }

    fun confirm(ctx: Context, overlay: Boolean, message: String, onYes: () -> Unit) {
        val d = MaterialAlertDialogBuilder(ctx)
            .setMessage(message)
            .setPositiveButton(R.string.yes) { _, _ -> onYes() }
            .setNegativeButton(R.string.cancel, null)
            .create()
        show(d, overlay, input = false)
    }

    /** Peringatan dengan judul dan tombol Tidak / Ya. */
    fun warn(ctx: Context, overlay: Boolean, title: String, message: String, onYes: () -> Unit) {
        val d = MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(R.string.yes) { _, _ -> onYes() }
            .setNegativeButton(R.string.no, null)
            .create()
        show(d, overlay, input = false)
    }

    fun items(ctx: Context, overlay: Boolean, title: String, items: List<String>, onPick: (Int) -> Unit) {
        val d = MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setItems(items.toTypedArray()) { _, which -> onPick(which) }
            .setNegativeButton(R.string.close, null)
            .create()
        show(d, overlay, input = false)
    }
}
