package dev.flick

import android.animation.ValueAnimator
import android.app.ActivityOptions
import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import kotlin.math.roundToInt

/**
 * Where each visible app icon is, read only when it's tapped (or Go picks it). Rows register an anchor
 * node on attach and remove it on detach; nothing runs per keystroke or per layout pass. Main thread only.
 */
internal class IconAnchors {
    private val nodes = HashMap<String, AnchorNode>()

    /** Window-space bounds of [key]'s icon as drawn now (panel scale/drag and scroll included), or null. */
    fun boundsInWindow(key: String): Rect? {
        val n = nodes[key] ?: return null
        if (!n.isAttached) return null
        val c = n.requireLayoutCoordinates()
        if (!c.isAttached) return null
        val r = c.boundsInWindow() // clipped to what's actually visible
        if (r.width < 1f || r.height < 1f) return null
        return Rect(r.left.roundToInt(), r.top.roundToInt(), r.right.roundToInt(), r.bottom.roundToInt())
    }

    fun modifier(key: String): Modifier = Modifier.then(AnchorElement(this, key))

    internal fun attach(key: String, node: AnchorNode) {
        nodes[key] = node
    }

    internal fun detach(key: String, node: AnchorNode) {
        if (nodes[key] === node) nodes.remove(key)
    }

    fun clear() = nodes.clear()
}

internal class AnchorNode(var anchors: IconAnchors, var key: String) : Modifier.Node() {
    override fun onAttach() = anchors.attach(key, this)
    override fun onDetach() = anchors.detach(key, this)
}

private class AnchorElement(val anchors: IconAnchors, val key: String) : ModifierNodeElement<AnchorNode>() {
    override fun create() = AnchorNode(anchors, key)
    override fun update(node: AnchorNode) {
        if (node.anchors === anchors && node.key == key) return
        node.anchors.detach(node.key, node)
        node.anchors = anchors
        node.key = key
        if (node.isAttached) anchors.attach(key, node)
    }
    override fun equals(other: Any?) = other is AnchorElement && other.anchors === anchors && other.key == key
    override fun hashCode() = 31 * System.identityHashCode(anchors) + key.hashCode()
    override fun InspectorInfo.inspectableProperties() {
        name = "iconAnchor"
    }
}

/**
 * Android's own icon-origin launch: ActivityOptions scale-up (or clip reveal) from the tapped icon,
 * built against an attached view of the panel window BEFORE the panel hides (the options record the
 * on-screen position at creation). Public APIs only; no overlay, bitmap or delay. Anything missing
 * (animations off, setting off, no/offscreen bounds) → null = the normal system launch.
 */
internal object LaunchAnim {
    class Spec(val sourceBounds: Rect, val options: Bundle?)

    /** The default: the app is usable after 120 ms instead of ~1/3 s. Also for links, AI apps and settings. */
    fun quick(context: Context, mode: String = Features.launchAnim, animatorsOn: Boolean = ValueAnimator.areAnimatorsEnabled()): Bundle? =
        if (mode != "quick" || !animatorsOn) null
        else ActivityOptions.makeCustomAnimation(context, R.anim.launch_in, R.anim.launch_hold).toBundle()

    fun build(source: View, iconInWindow: Rect?, mode: String = Features.launchAnim, animatorsOn: Boolean = ValueAnimator.areAnimatorsEnabled()): Spec? {
        if (iconInWindow == null || iconInWindow.isEmpty || !source.isAttachedToWindow) return null
        val win = IntArray(2).also { source.getLocationInWindow(it) }
        val scr = IntArray(2).also { source.getLocationOnScreen(it) }
        // Screen-space icon bounds: LauncherApps passes these to the launched app as its source bounds.
        val onScreen = Rect(iconInWindow).apply { offset(scr[0] - win[0], scr[1] - win[1]) }
        val dm = source.resources.displayMetrics
        if (!Rect.intersects(onScreen, Rect(0, 0, dm.widthPixels, dm.heightPixels))) return null
        if (mode == "off" || !animatorsOn) return Spec(onScreen, null)
        if (mode == "quick") return Spec(onScreen, quick(source.context, mode, animatorsOn))
        // Relative to the source view, as ActivityOptions expects.
        val x = iconInWindow.left - win[0]
        val y = iconInWindow.top - win[1]
        val opts = when (mode) {
            "clip" -> ActivityOptions.makeClipRevealAnimation(source, x, y, iconInWindow.width(), iconInWindow.height())
            else -> ActivityOptions.makeScaleUpAnimation(source, x, y, iconInWindow.width(), iconInWindow.height())
        }
        return Spec(onScreen, opts.toBundle())
    }
}
