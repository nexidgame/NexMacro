package com.nex.macro.core

import org.json.JSONObject
import java.util.Calendar

/**
 * Pemicu "Stop After": tanpa batas, setelah sekian waktu, pada jam tertentu, atau setelah N putaran.
 * Pada mode multi 1 putaran = satu kali melewati seluruh daftar target; pada mode tunggal = 1 klik.
 * Nilai bawaan mengikuti referensi: 0 ms, 12:00, 0 putaran (0 = tanpa batas).
 */
data class StopRule(
    var mode: Int = INDEFINITE,
    var durationMs: Int = 0,
    var hour: Int = 12,
    var minute: Int = 0,
    var runs: Int = 0,
) {
    /** Lama berjalan dalam milidetik (-1 = tanpa batas; 0 = langsung berhenti, seperti ori). */
    fun durationMillis(): Long = if (mode == DURATION) durationMs.toLong() else -1L

    /** Batas putaran/eksekusi (-1 = tanpa batas; 0 = langsung berhenti tanpa mengetuk, seperti ori). */
    fun runLimit(): Int = if (mode == RUN_COUNT) runs else -1

    /** Waktu henti (epoch ms) untuk mode AT_TIME: kemunculan berikutnya dari jam:menit tsb. */
    fun atMillis(): Long {
        if (mode != AT_TIME) return 0L
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis < System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    fun toJson(): JSONObject = JSONObject()
        .put("mode", mode).put("durationMs", durationMs)
        .put("hour", hour).put("minute", minute).put("runs", runs)

    companion object {
        /** Bawaan mode multi & konfigurasi baru: 2 menit, 12:00, 50 putaran (sesuai referensi). */
        fun defaultMulti() = StopRule(durationMs = 120_000, runs = 50)

        const val INDEFINITE = 0
        const val DURATION = 1
        const val AT_TIME = 2
        const val RUN_COUNT = 3

        fun fromJson(o: JSONObject?): StopRule {
            if (o == null) return StopRule()
            // Data lama menyimpan "minutes"; tetap dibaca agar konfigurasi lama tidak rusak.
            val ms = if (o.has("durationMs")) o.optInt("durationMs", 0)
            else o.optInt("minutes", 0).coerceIn(0, 10_080) * 60_000
            return StopRule(
                mode = o.optInt("mode", INDEFINITE).coerceIn(0, 3),
                durationMs = ms.coerceAtLeast(0),
                hour = o.optInt("hour", 12).coerceIn(0, 23),
                minute = o.optInt("minute", 0).coerceIn(0, 59),
                runs = o.optInt("runs", 0).coerceAtLeast(0),
            )
        }

        fun fromString(s: String?): StopRule =
            runCatching { fromJson(JSONObject(s ?: "")) }.getOrDefault(StopRule())
    }
}
