package dev.flick.benchmark

import android.util.Log
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.TraceMetric
import androidx.benchmark.traceprocessor.TraceProcessor

/**
 * T_show from the trace, across processes:
 *   T0  = start of the service's `Flick.T0` slice (onPrepareToShowSession).
 *   end = end of the first RenderThread `DrawFrame*` slice in any Flick process after T0.
 * Also reports the app's own FrameMetrics number (counter `Flick.tShowUs`) as a cross-check, and logs
 * the top slices between T0 and end (tag FlickBench) so a regression can be broken down.
 */
@OptIn(ExperimentalMetricApi::class)
class FlickOpenMetric : TraceMetric() {

    override fun getMeasurements(captureInfo: CaptureInfo, traceSession: TraceProcessor.Session): List<Measurement> {
        val pkg = captureInfo.targetPackageName
        val t0 = traceSession.query(
            """
            select s.ts as ts from slice s
              join thread_track tt on s.track_id = tt.id join thread using(utid) join process p using(upid)
            where s.name = 'Flick.T0' and p.name like '$pkg%'
            order by s.ts desc limit 1
            """,
        ).firstOrNull()?.long("ts") ?: error("no Flick.T0 slice in trace: Flick never got a show call")

        val end = traceSession.query(
            """
            select s.ts + s.dur as e from slice s
              join thread_track tt on s.track_id = tt.id join thread t using(utid) join process p using(upid)
            where p.name like '$pkg%' and t.name = 'RenderThread' and s.name like 'DrawFrame%' and s.ts > $t0
            order by s.ts limit 1
            """,
        ).firstOrNull()?.long("e") ?: error("no Flick frame after T0")

        val appUs = traceSession.query(
            """
            select c.value as v from counter c join process_counter_track t on c.track_id = t.id
            where t.name = 'Flick.tShowUs' and c.ts > $t0 order by c.ts limit 1
            """,
        ).firstOrNull()?.double("v")

        val top = traceSession.query(
            """
            select p.name as proc, t.name as thread, s.name as name, sum(s.dur) as d, count(*) as n from slice s
              join thread_track tt on s.track_id = tt.id join thread t using(utid) join process p using(upid)
            where p.name like '$pkg%' and s.ts >= $t0 and s.ts < $end and s.depth < 6
            group by 1, 2, 3 order by d desc limit 30
            """,
        ).joinToString("\n") { r ->
            "  %7.2f ms  x%-3d %s/%s  %s".format(r.long("d") / 1e6, r.long("n"), r.string("proc"), r.string("thread"), r.string("name"))
        }
        // What the system does on our behalf in the same window (window manager, SurfaceFlinger).
        val system = traceSession.query(
            """
            select p.name as proc, t.name as thread, s.name as name, sum(s.dur) as d, count(*) as n from slice s
              join thread_track tt on s.track_id = tt.id join thread t using(utid) join process p using(upid)
            where (p.name = 'system_server' or p.name like '%surfaceflinger') and s.ts >= $t0 and s.ts < $end and s.depth < 4
            group by 1, 2, 3 order by d desc limit 25
            """,
        ).joinToString("\n") { r ->
            "  %7.2f ms  x%-3d %s/%s  %s".format(r.long("d") / 1e6, r.long("n"), r.string("proc"), r.string("thread"), r.string("name"))
        }
        Log.i("FlickBench", "open tShow=%.2f ms app=%s\n%s\n -- system --\n%s".format((end - t0) / 1e6, appUs?.let { "%.2f".format(it / 1e3) }, top, system))

        return buildList {
            add(Measurement("tShowMs", (end - t0) / 1e6))
            if (appUs != null) add(Measurement("tShowAppMs", appUs / 1e3))
        }
    }
}
