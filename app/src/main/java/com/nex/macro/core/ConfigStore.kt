package com.nex.macro.core

import android.content.Context
import android.view.WindowManager
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

data class LoadedConfig(
    val targets: List<MacroTarget>,
    val stop: StopRule,
    /** Arah layar saat disimpan (0-3), -1 bila tidak diketahui. Seperti ori, dipakai untuk memutar posisi saat dimuat. */
    val rot: Int = -1,
)

/** Menyimpan / memuat konfigurasi multi target bernama (JSON di SharedPreferences). */
object ConfigStore {
    private fun sp(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("nex_macro_configs", Context.MODE_PRIVATE)

    private fun meta(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("nex_macro_configs_meta", Context.MODE_PRIVATE)

    private fun nextOrder(ctx: Context): Long {
        val m = meta(ctx)
        val n = m.getLong("counter", 0L) + 1
        m.edit { putLong("counter", n) }
        return n
    }

    @Suppress("DEPRECATION")
    fun currentRotation(ctx: Context): Int =
        (ctx.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation

    /** Urutan daftar seperti ori: menurut urutan pembuatan (id naik), bukan abjad. */
    fun names(ctx: Context): List<String> {
        val all = sp(ctx).all
        return all.keys.sortedWith(
            compareBy<String>({ runCatching { JSONObject(all[it] as String).optLong("order", 0L) }.getOrDefault(0L) })
                .thenBy { it.lowercase() }
        )
    }

    fun exists(ctx: Context, name: String): Boolean = sp(ctx).contains(name)

    /** [rot] null = pertahankan arah layar yang sudah tersimpan (mis. saat mengedit lewat layar konfigurasi). */
    fun save(ctx: Context, name: String, targets: List<MacroTarget>, stop: StopRule, rot: Int? = null, renew: Boolean = false) {
        val arr = JSONArray()
        targets.forEach { arr.put(it.toJson()) }
        val old = sp(ctx).getString(name, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        // Seperti ori: simpan/perbarui dari overlay = hapus lalu sisip baris baru (pindah ke akhir daftar)
        val order = if (renew) nextOrder(ctx) else (old?.optLong("order", 0L)?.takeIf { it > 0 } ?: nextOrder(ctx))
        val keptRot = old?.optInt("rot", -1)?.takeIf { it in 0..3 }
        val obj = JSONObject().put("targets", arr).put("stop", stop.toJson())
            .put("order", order).put("rot", rot ?: keptRot ?: currentRotation(ctx))
        sp(ctx).edit { putString(name, obj.toString()) }
    }

    fun load(ctx: Context, name: String): LoadedConfig? {
        val raw = sp(ctx).getString(name, null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("targets") ?: JSONArray()
            val list = (0 until arr.length()).map { MacroTarget.fromJson(arr.getJSONObject(it)) }
            LoadedConfig(list, StopRule.fromJson(obj.optJSONObject("stop")), obj.optInt("rot", -1))
        }.getOrNull()
    }

    fun delete(ctx: Context, name: String) {
        sp(ctx).edit { remove(name) }
    }

    /** @return false bila nama baru sudah dipakai konfigurasi lain. */
    /** [overwrite] = true: konfigurasi lain bernama [new] dihapus dulu (seperti ori setelah konfirmasi timpa). */
    fun rename(ctx: Context, old: String, new: String, overwrite: Boolean = false): Boolean {
        if (old == new) return true
        if (exists(ctx, new) && !overwrite) return false
        val raw = sp(ctx).getString(old, null) ?: return false
        sp(ctx).edit {
            if (overwrite) remove(new)
            putString(new, raw)
            remove(old)
        }
        if (Prefs.currentConfig == old) Prefs.currentConfig = new
        return true
    }

    /** @return false bila konfigurasi asal tidak ada atau nama salinan sudah dipakai. */
    fun copy(ctx: Context, name: String, newName: String, overwrite: Boolean = false): Boolean {
        if (exists(ctx, newName) && !overwrite) return false
        val raw = sp(ctx).getString(name, null) ?: return false
        // Salinan mendapat urutan baru (di akhir daftar), seperti baris baru di ori
        val copied = runCatching { JSONObject(raw).put("order", nextOrder(ctx)).toString() }.getOrDefault(raw)
        sp(ctx).edit { putString(newName, copied) }
        return true
    }

    /** @return false bila nama sudah dipakai. */
    fun create(ctx: Context, name: String): Boolean {
        if (exists(ctx, name)) return false
        // Seperti ori: konfigurasi baru memakai pengaturan "berhenti setelah" multi yang tersimpan
        save(ctx, name, emptyList(), Prefs.multiStop)
        return true
    }

    /** Membuat ulang konfigurasi kosong dengan nama yang sudah ada (menimpa yang lama). */
    fun overwriteEmpty(ctx: Context, name: String) {
        // Seperti ori: hapus lalu sisip baru (pindah ke akhir daftar, arah layar saat ini)
        save(ctx, name, emptyList(), Prefs.multiStop, currentRotation(ctx), true)
    }
}
