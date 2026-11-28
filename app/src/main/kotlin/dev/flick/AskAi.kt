package dev.flick

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import android.util.Log

internal class AiProvider(val name: String, val pkg: String)

/** An installed AI app: its launcher entry (icon + plain open) and its text share target, if it has one. */
internal class AiTarget(val provider: AiProvider, val app: AppEntry, val share: ComponentName?)

/**
 * "Ask AI": hand the typed query to an AI app. None of these apps documents a "prefilled prompt" deep
 * link (2026-11 research), but the standard text share (ACTION_SEND text/plain) is how Android passes
 * text into another app's composer. So: share target if the app has one, else copy the query and open
 * the app. Everything is resolved on the Io thread when the index publishes, never on the hot path.
 */
internal object AskAi {
    /** In the user's order. Muse from Meta is com.facebook.aura. */
    val PROVIDERS = listOf(
        AiProvider("ChatGPT", "com.openai.chatgpt"),
        AiProvider("Claude", "com.anthropic.claude"),
        AiProvider("Gemini", "com.google.android.apps.bard"),
        AiProvider("Muse", "com.facebook.aura"),
    )

    /** Installed providers only, in [PROVIDERS] order. Swapped atomically; same instance if unchanged. */
    @Volatile var targets: List<AiTarget> = emptyList()
        private set

    /** Io thread, from SearchIndex.publish. Returns true if the list changed. */
    fun resolve(context: Context, apps: List<AppEntry>): Boolean {
        val me = Process.myUserHandle()
        val pm = context.packageManager
        val next = ordered().mapNotNull { p ->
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
        val old = targets
        val same = old.size == next.size && old.indices.all { i ->
            old[i].app.key == next[i].app.key && old[i].app.version == next[i].app.version && old[i].share == next[i].share
        }
        if (same) return false
        // The Ask AI card is on screen from frame 1, like the suggestions: icons first, then publish.
        IconCache.preload(next.map { it.app })
        targets = next
        return true
    }

    /** PROVIDERS in the user's order (Settings). */
    fun ordered(): List<AiProvider> {
        val order = Features.aiOrder
        return PROVIDERS.sortedBy { p -> order.indexOf(p.pkg).let { if (it < 0) Int.MAX_VALUE else it } }
    }

    /** After a reorder in Settings: same targets (icons already loaded), new order; the panel syncs on show. */
    fun reorder() {
        val order = Features.aiOrder
        targets = targets.sortedBy { t -> order.indexOf(t.provider.pkg).let { if (it < 0) Int.MAX_VALUE else it } }
    }

    /** Main thread. Blank query → just open the app. Otherwise share the query into it. */
    fun ask(session: FlickSession, t: AiTarget, query: String) {
        val q = query.trim()
        if (q.isEmpty()) {
            session.launchApp(t.app)
            return
        }
        val share = t.share
        if (share != null && session.tryStartIntent(send(q).setComponent(share))) {
            SearchIndex.recordLaunch(t.app)
            return
        }
        copyAndOpen(session, t, q)
    }

    /** Main thread. The fallback (and the long-press action): query on the clipboard, app opened. */
    fun copyAndOpen(session: FlickSession, t: AiTarget, query: String) {
        val q = query.trim()
        if (q.isNotEmpty()) copy(session.context, q)
        session.launchApp(t.app)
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
