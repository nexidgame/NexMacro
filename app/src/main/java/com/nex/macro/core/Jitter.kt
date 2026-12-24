package com.nex.macro.core

import java.util.Random

/** Pengacakan jeda: nilai acak di rentang [-range, +range] ditambahkan ke jeda dasar. */
object Jitter {
    private val rnd = Random()

    /** Seperti ori: acak di antara (base - range, minimal 0) dan (base + range), batas ikut terhitung. */
    fun delay(base: Int, range: Int): Long {
        if (range <= 0) return base.coerceAtLeast(0).toLong()
        val min = (base - range).coerceAtLeast(0)
        val max = base + range
        return (min + rnd.nextInt(max - min + 1)).toLong()
    }
}
