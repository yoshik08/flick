package dev.flick

import android.content.Context
import java.io.File
import kotlin.math.pow

/**
 * Launch frecency with exponential decay: each launch adds 1, and the score halves every 7 days.
 * Updated on the main thread (an immutable map swap), persisted on the Io thread.
 */
internal object Frecency {
    const val HALF_LIFE_MS = 7 * 24 * 3600 * 1000.0

    private class Rec(val score: Double, val atMs: Long)

    @Volatile private var recs: Map<String, Rec> = emptyMap()

    fun decayed(score: Double, atMs: Long, nowMs: Long): Double =
        if (nowMs <= atMs) score else score * 2.0.pow(-(nowMs - atMs) / HALF_LIFE_MS)

    fun value(key: String, nowMs: Long): Double {
        val r = recs[key] ?: return 0.0
        return decayed(r.score, r.atMs, nowMs)
    }

    /** Main thread. */
    fun record(context: Context, key: String) {
        val now = System.currentTimeMillis()
        val next = HashMap(recs)
        next[key] = Rec(value(key, now) + 1.0, now)
        recs = next
        Io.handler.post { save(saveFile ?: file(context), next) } // file resolved on Io, not the launch path
    }

    @Volatile private var saveFile: File? = null

    /**
     * Io thread, at service start. Unreadable rows are skipped (vNext: one bad number used to throw and
     * abort index start); an unreadable file keeps the in-memory history instead of wiping it.
     */
    fun load(context: Context) {
        val f = file(context)
        saveFile = f
        val lines = IndexFiles.readLines(f) ?: return
        val map = HashMap<String, Rec>()
        for (line in lines) IndexFiles.parseFrecencyLine(line)?.let { map[it.key] = Rec(it.score, it.atMs) }
        if (map.isNotEmpty() || recs.isEmpty()) recs = map
    }

    private fun save(f: File, map: Map<String, Rec>) {
        IndexFiles.writeLines(f, map.asSequence().map { (k, r) -> "$k\t${r.score}\t${r.atMs}" })
    }

    private fun file(context: Context) = File(context.filesDir, "frecency.tsv")
}
