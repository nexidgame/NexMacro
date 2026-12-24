package com.nex.macro

import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton
import com.nex.macro.core.ConfigStore
import com.nex.macro.core.Prefs
import com.nex.macro.databinding.ActivityAutostartBinding
import com.nex.macro.databinding.ItemAppBinding
import com.nex.macro.service.ClickerService
import com.nex.macro.ui.Dialogs
import com.nex.macro.ui.UiKit
import com.nex.macro.ui.applySystemBarsPadding
import java.util.concurrent.Executors

/**
 * Pilih aplikasi yang akan memunculkan overlay Nex Macro secara otomatis saat dibuka.
 * Ketuk sebuah aplikasi untuk memilih tindakan: tidak melakukan apa-apa, buka mode tunggal,
 * buka mode multi (tanpa konfigurasi), atau muat sebuah konfigurasi tersimpan.
 */
class AutoStartActivity : AppCompatActivity() {

    private data class AppItem(val label: String, val pkg: String, val icon: Drawable)

    private lateinit var b: ActivityAutostartBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityAutostartBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarsPadding()
        b.toolbar.setNavigationOnClickListener { finish() }

        b.swAutoClick.isChecked = Prefs.autoStartClick
        b.swAutoClick.setOnCheckedChangeListener { _, on -> Prefs.autoStartClick = on }

        b.list.layoutManager = LinearLayoutManager(this)

        Executors.newSingleThreadExecutor().execute {
            val pm = packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val apps = pm.queryIntentActivities(intent, 0)
                .asSequence()
                .filter { it.activityInfo.packageName != packageName }
                .map { AppItem(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.loadIcon(pm)) }
                .distinctBy { it.pkg }
                .sortedBy { it.label.lowercase() }
                .toList()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                b.progress.visibility = View.GONE
                b.list.visibility = View.VISIBLE
                b.list.adapter = Adapter(apps)
            }
        }
    }

    private fun actionLabel(a: Prefs.AutoAction): String? = when (a.action) {
        Prefs.AUTO_SINGLE -> getString(R.string.auto_single)
        Prefs.AUTO_MULTI -> getString(R.string.auto_multi)
        Prefs.AUTO_CONFIG -> getString(R.string.auto_config) + " " + a.config
        Prefs.AUTO_LEGACY -> getString(R.string.auto_last_mode)
        else -> null
    }

    /** Dialog "Pengaturan": pilih tindakan bawaan saat aplikasi ini dibuka. */
    private fun showActionDialog(item: AppItem, onSaved: () -> Unit) {
        val cur = Prefs.autoActionOf(item.pkg)
        var selected = when (cur.action) {
            Prefs.AUTO_LEGACY ->
                if (Prefs.lastMode == ClickerService.MODE_SINGLE) Prefs.AUTO_SINGLE else Prefs.AUTO_MULTI
            else -> cur.action
        }
        val configs = ConfigStore.names(this)
        if (selected == Prefs.AUTO_CONFIG && cur.config !in configs) selected = Prefs.AUTO_NONE

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(this@AutoStartActivity, 24), UiKit.dp(this@AutoStartActivity, 8),
                UiKit.dp(this@AutoStartActivity, 24), 0)
        }
        box.addView(TextView(this).apply {
            text = getString(R.string.auto_dlg_desc)
            setTextColor(ContextCompat.getColor(this@AutoStartActivity, R.color.on_surface_variant))
            textSize = 14f
            setPadding(0, 0, 0, UiKit.dp(this@AutoStartActivity, 8))
        })

        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val options = listOf(
            Prefs.AUTO_NONE to R.string.auto_none,
            Prefs.AUTO_SINGLE to R.string.auto_single,
            Prefs.AUTO_MULTI to R.string.auto_multi,
            Prefs.AUTO_CONFIG to R.string.auto_config,
        )
        val ids = mutableMapOf<Int, Int>() // action -> view id
        for ((action, label) in options) {
            val rb = MaterialRadioButton(this).apply {
                id = View.generateViewId()
                text = getString(label)
                textSize = 15f
                if (action == Prefs.AUTO_CONFIG && configs.isEmpty()) isEnabled = false
            }
            ids[action] = rb.id
            group.addView(rb)
        }
        box.addView(group)

        val spinner = Spinner(this, Spinner.MODE_DROPDOWN).apply {
            adapter = ArrayAdapter(this@AutoStartActivity, android.R.layout.simple_spinner_dropdown_item, configs)
            val at = configs.indexOf(cur.config)
            if (at >= 0) setSelection(at)
            setPadding(UiKit.dp(this@AutoStartActivity, 24), 0, 0, 0)
        }
        box.addView(spinner)

        fun syncSpinner() {
            spinner.isEnabled = selected == Prefs.AUTO_CONFIG
            spinner.alpha = if (spinner.isEnabled) 1f else 0.4f
        }
        group.check(ids[selected] ?: ids.getValue(Prefs.AUTO_NONE))
        syncSpinner()
        group.setOnCheckedChangeListener { _, checkedId ->
            selected = ids.entries.firstOrNull { it.value == checkedId }?.key ?: Prefs.AUTO_NONE
            syncSpinner()
        }

        val d = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.auto_dlg_title)
            .setView(box)
            .setPositiveButton(R.string.save) { _, _ ->
                val cfg = if (selected == Prefs.AUTO_CONFIG) (spinner.selectedItem as? String).orEmpty() else ""
                val action = if (selected == Prefs.AUTO_CONFIG && cfg.isEmpty()) Prefs.AUTO_NONE else selected
                Prefs.setAutoAction(item.pkg, Prefs.AutoAction(action, cfg))
                onSaved()
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
        Dialogs.show(d, false, input = false)
    }

    private inner class Adapter(private val items: List<AppItem>) : RecyclerView.Adapter<Adapter.VH>() {

        inner class VH(val vb: ItemAppBinding) : RecyclerView.ViewHolder(vb.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(ItemAppBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            val act = Prefs.autoActionOf(item.pkg)
            holder.vb.imgIcon.setImageDrawable(item.icon)
            holder.vb.tvLabel.text = item.label
            holder.vb.tvPackage.text = actionLabel(act)?.let { "${item.pkg} · $it" } ?: item.pkg
            holder.vb.check.isChecked = act.action != Prefs.AUTO_NONE
            holder.vb.root.setOnClickListener {
                showActionDialog(item) {
                    holder.bindingAdapterPosition.takeIf { p -> p >= 0 }?.let { p -> notifyItemChanged(p) }
                }
            }
        }
    }
}
