package dev.flick

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Regression: one bad row used to throw (toLong/toInt/toDouble) and abort index start in the shared process. */
class IndexFilesTest {
    @Test fun snapshot_validRowRoundTrips() {
        val r = IndexFiles.SnapshotRow("com.a", "com.a.Main", 0, 12345, "App\tName\nX")
        val back = IndexFiles.parseSnapshotLine(IndexFiles.snapshotLine(r))
        assertNotNull(back)
        assertEquals("com.a", back!!.pkg)
        assertEquals(12345, back.version)
        assertEquals("App Name X", back.label) // tabs/newlines can't break the format
    }

    @Test fun snapshot_badRowsAreSkippedNotFatal() {
        for (line in listOf(
            "", "garbage", "a\tb\tc\td", "a\tb\tNaN\t1\tLabel", "a\tb\t0\tbig\tLabel",
            "a\tb\t0\t99999999999\tLabel", "\tb\t0\t1\tLabel", "a\tb\t0\t1\t ", "a\tb\t0\t1\tL\textra",
        )) assertNull("\"$line\"", IndexFiles.parseSnapshotLine(line))
    }

    @Test fun frecency_validAndInvalid() {
        val ok = IndexFiles.parseFrecencyLine("com.a/Main/0\t2.5\t1700000000000")
        assertNotNull(ok)
        assertEquals(2.5, ok!!.score, 0.0)
        for (line in listOf(
            "k\tabc\t1", "k\t1\tx", "k\tNaN\t1", "k\tInfinity\t1", "k\t-1\t1", "k\t1\t0", "\t1\t1", "k\t1", "k\t1\t2\t3",
        )) assertNull("\"$line\"", IndexFiles.parseFrecencyLine(line))
    }
}
