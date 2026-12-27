package dev.flick

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Process
import android.util.Log
import java.util.concurrent.atomic.AtomicInteger

internal class AiProvider(val name: String, val pkg: String)

/** An installed AI app: its launcher entry (icon + plain open) and its text share target, if it has one. */
internal class AiTarget(val provider: AiProvider, val app: AppEntry, val share: ComponentName?)

/**
 * "Ask AI": hand the typed query to an AI app. None of these apps documents a "prefilled prompt" deep
 * link (2026-11 research), but the standard text share (ACTION_SEND text/plain) is how Android passes
 * text into another app's composer. So: share target if the app has one, else copy the query and open
 * the app.
 *
 * vNext: resolution is NOT part of the index publish. It runs as its own Io task after the app snapshot
 * and suggestions are out, never while the feature is off, and a generation number drops a result that
 * was overtaken (setting switched, apps changed) while it was in flight. Order is applied when read
 * ([current]), so a reorder never needs a Binder round trip and can't race one.
 */
internal object AskAi {
    /** In the user's default order. Muse from Meta is com.facebook.aura. */
    val PROVIDERS = listOf(
        AiProvider("ChatGPT", "com.openai.chatgpt"),
        AiProvider("Claude", "com.anthropic.claude"),
        AiProvider("Gemini", "com.google.android.apps.bard"),
        AiProvider("Muse", "com.facebook.aura"),
    )

    private val generation = AtomicInteger()

    /** Installed providers in PROVIDERS order (unsorted). Written on Io, read anywhere. */
    @Volatile private var resolved: List<AiTarget> = emptyList()

    /** Main thread: notified when [resolved] changes (the panel re-reads [current]). */
    @Volatile var onChanged: (() -> Unit)? = null

    fun resolvedCount() = resolved.size
    fun resolvedApps(): List<AppEntry> = resolved.map { it.app }

    /** Any thread. Schedules a resolve against the latest index; supersedes any resolve in flight. */
    fun requestRefresh(context: Context) {
        if (!Features.askAi) return
        val gen = generation.incrementAndGet()
        val app = context.applicationContext
        Io.handler.post {
            if (gen != generation.get() || !Features.askAi) return@post
            val next = try {
                resolve(app, SearchIndex.apps)
            } catch (e: RuntimeException) {
                Log.w(Perf.TAG, "ask ai resolve failed: $e")
                return@post
            }
            // Re-check after the Binder calls: a toggle or a newer index while we worked wins.
            if (gen != generation.get() || !Features.askAi) return@post
            if (!sameAs(resolved, next)) {
                IconCache.preload(next.map { it.app }) // drawable the moment the card appears
                resolved = next
                Io.main.post { onChanged?.invoke() }
            }
        }
    }

    /** Feature switched off: drop in-flight work and the targets. */
    fun clear() {
        generation.incrementAndGet()
        if (resolved.isNotEmpty()) {
            resolved = emptyList()
            Io.main.post { onChanged?.invoke() }
        }
    }

    /** Io thread. */
    private fun resolve(context: Context, apps: List<AppEntry>): List<AiTarget> {
        val me = Process.myUserHandle()
        val pm = context.packageManager
        return PROVIDERS.mapNotNull { p ->
            val entries = apps.filter { it.component.packageName == p.pkg }
            val app = entries.firstOrNull { it.user == me } ?: entries.firstOrNull() ?: return@mapNotNull null
            // A share target only helps in our own profile (startActivity can't cross into the work profile).
            val share = if (app.user != me) null else try {
                pm.queryIntentActivities(send("").setPackage(p.pkg), PackageManager.ResolveInfoFlags.of(0))
                    .firstOrNull { it.activityInfo.exported }
                    ?.activityInfo?.let { ComponentName(it.packageName, it.name) }
            } catch (e: RuntimeException) {
                null
            }
            AiTarget(p, app, share)
        }
    }

    private fun sameAs(a: List<AiTarget>, b: List<AiTarget>) = a.size == b.size && a.indices.all { i ->
        a[i].app.key == b[i].app.key && a[i].app.version == b[i].app.version && a[i].share == b[i].share
    }

    // ---- Main thread below ----

    private var cacheSrc: List<AiTarget>? = null
    private var cacheOrder: List<String>? = null
    private var cache: List<AiTarget> = emptyList()

    /** Main thread. Enabled + installed targets in the user's order; the same instance until either changes. */
    fun current(): List<AiTarget> {
        if (!Features.askAi) return emptyList()
        val src = resolved
        val order = Features.aiOrder
        if (src !== cacheSrc || order !== cacheOrder) {
            cache = ordered(src, order)
            cacheSrc = src
            cacheOrder = order
        }
        return cache
    }

    /** PROVIDERS in the user's order (Settings). */
    fun ordered(): List<AiProvider> = PROVIDERS.sortedBy { rank(Features.aiOrder, it.pkg) }

    internal fun ordered(src: List<AiTarget>, order: List<String>): List<AiTarget> = src.sortedBy { rank(order, it.provider.pkg) }

    private fun rank(order: List<String>, pkg: String) = order.indexOf(pkg).let { if (it < 0) Int.MAX_VALUE else it }

    /** Blank query → just open the app (from its icon if [iconBounds]). Otherwise share the query into it. */
    fun ask(session: FlickSession, t: AiTarget, query: String, iconBounds: Rect? = null) {
        val q = query.trim()
        if (q.isEmpty()) {
            session.launchApp(t.app, iconBounds)
            return
        }
        val share = t.share
        if (share == null) return copyAndOpen(session, t, q, iconBounds)
        session.startIntent(send(q).setComponent(share)) { started ->
            if (started) SearchIndex.recordLaunch(t.app) else copyAndOpen(session, t, q, iconBounds)
        }
    }

    /** The fallback (and the long-press action): query on the clipboard, app opened. */
    fun copyAndOpen(session: FlickSession, t: AiTarget, query: String, iconBounds: Rect? = null) {
        val q = query.trim()
        if (q.isNotEmpty()) copy(session.context, q)
        session.launchApp(t.app, iconBounds)
    }

    fun copy(context: Context, text: String) {
        try {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Flick", text))
        } catch (e: RuntimeException) {
            Log.w(Perf.TAG, "clipboard: $e")
        }
    }

    private fun send(text: String) = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
}
