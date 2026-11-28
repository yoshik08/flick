package dev.flick

import android.util.AtomicFile
import android.util.Log
import java.io.File
import java.io.IOException

/**
 * On-disk formats, parsed record by record: a bad row is skipped, never fatal (vNext: the old loaders
 * used throwing number parsers, so one corrupt line could abort initialization in the shared process).
 * Pure functions so the rules are unit-tested.
 */
internal object IndexFiles {
    /** apps.tsv: package, class, user serial, version, label. */
    class SnapshotRow(val pkg: String, val cls: String, val serial: Long, val version: Int, val label: String)

    fun parseSnapshotLine(line: String): SnapshotRow? {
        val p = line.split('\t')
        if (p.size != 5) return null
        val serial = p[2].toLongOrNull() ?: return null
        val version = p[3].toIntOrNull() ?: return null
        if (p[0].isBlank() || p[1].isBlank() || p[4].isBlank()) return null
        return SnapshotRow(p[0], p[1], serial, version, p[4])
    }

    fun snapshotLine(r: SnapshotRow) = buildString {
        append(r.pkg).append('\t').append(r.cls).append('\t').append(r.serial).append('\t').append(r.version).append('\t')
        append(r.label.replace('\t', ' ').replace('\n', ' '))
    }

    /** frecency.tsv: key, score, last launch (epoch ms). */
    class FrecencyRow(val key: String, val score: Double, val atMs: Long)

    fun parseFrecencyLine(line: String): FrecencyRow? {
        val p = line.split('\t')
        if (p.size != 3 || p[0].isBlank()) return null
        val score = p[1].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        val at = p[2].toLongOrNull()?.takeIf { it > 0 } ?: return null
        return FrecencyRow(p[0], score, at)
    }

    /** Lines of [f] (via AtomicFile, which also recovers an interrupted write), or null if unreadable. */
    fun readLines(f: File): List<String>? {
        val af = AtomicFile(f)
        if (!af.baseFile.exists()) return emptyList()
        return try {
            af.openRead().bufferedReader().use { it.readLines() }
        } catch (e: IOException) {
            Log.w(Perf.TAG, "unreadable ${f.name}: $e")
            null
        }
    }

    /** Checked atomic write: synced temp file, then rename; on failure the old file stays intact. */
    fun writeLines(f: File, lines: Sequence<String>): Boolean {
        val af = AtomicFile(f)
        val out = try {
            af.startWrite()
        } catch (e: IOException) {
            Log.w(Perf.TAG, "can't write ${f.name}: $e")
            return false
        }
        return try {
            val w = out.bufferedWriter()
            for (l in lines) w.append(l).append('\n')
            w.flush()
            af.finishWrite(out) // fsync + rename
            true
        } catch (e: IOException) {
            af.failWrite(out)
            Log.w(Perf.TAG, "write failed ${f.name}: $e")
            false
        }
    }
}
