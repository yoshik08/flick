package dev.flick

import android.app.Activity
import android.graphics.Rect
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Icon-origin launch options (vNext step 4): built only when they can be right, else the system default. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h805dp-xxhdpi")
class LaunchAnimTest {
    private fun attachedView(): FrameLayout {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val v = FrameLayout(a)
        a.setContentView(v)
        return v
    }

    @Test fun scaleUp_fromTheIcon_withScreenSourceBounds() {
        val v = attachedView()
        val icon = Rect(100, 1800, 268, 1968)
        val spec = LaunchAnim.build(v, icon, mode = "scale", animatorsOn = true)
        assertNotNull(spec)
        assertEquals(168, spec!!.sourceBounds.width())
        val opts = spec.options!!
        assertEquals(2 /* ActivityOptions.ANIM_SCALE_UP */, opts.getInt("android:activity.animType"))
        assertEquals(icon.width(), opts.getInt("android:activity.animWidth"))
    }

    @Test fun quick_isTheDefault_andKeepsTheIconBounds() {
        val spec = LaunchAnim.build(attachedView(), Rect(100, 1800, 268, 1968), animatorsOn = true)!!
        assertEquals(168, spec.sourceBounds.width())
        assertEquals(1 /* ActivityOptions.ANIM_CUSTOM */, spec.options!!.getInt("android:activity.animType"))
        assertNull(LaunchAnim.quick(attachedView().context, mode = "quick", animatorsOn = false))
        assertNull(LaunchAnim.quick(attachedView().context, mode = "scale", animatorsOn = true))
    }

    @Test fun clipReveal_isTheAlternative() {
        val spec = LaunchAnim.build(attachedView(), Rect(100, 1800, 268, 1968), mode = "clip", animatorsOn = true)
        assertEquals(11 /* ActivityOptions.ANIM_CLIP_REVEAL */, spec!!.options!!.getInt("android:activity.animType"))
    }

    @Test fun animationsOffOrSettingOff_keepBoundsButNoAnimation() {
        val v = attachedView()
        assertNull(LaunchAnim.build(v, Rect(100, 1800, 268, 1968), mode = "scale", animatorsOn = false)!!.options)
        assertNull(LaunchAnim.build(v, Rect(100, 1800, 268, 1968), mode = "off", animatorsOn = true)!!.options)
    }

    @Test fun missingOrOffscreenBounds_normalLaunch() {
        val v = attachedView()
        assertNull(LaunchAnim.build(v, null, mode = "scale", animatorsOn = true))
        assertNull(LaunchAnim.build(v, Rect(), mode = "scale", animatorsOn = true))
        assertNull(LaunchAnim.build(v, Rect(5000, 5000, 5100, 5100), mode = "scale", animatorsOn = true))
    }
}
