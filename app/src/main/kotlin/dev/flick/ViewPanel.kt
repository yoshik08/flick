package dev.flick

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** The identical panel and choreography in plain Views, for Phase 1 experiment B. */
internal class ViewPanel(private val context: Context, private val session: FlickSession) : Panel {

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).roundToInt()

    private val colors = PanelColors.of(context)
    private var apps: List<AppEntry> = emptyList()
    private val icons = ArrayList<ImageView>(AppStore.SUGGESTIONS)
    private val labels = ArrayList<TextView>(AppStore.SUGGESTIONS)
    private val field: EditText
    private val card: LinearLayout
    private val cardParams: FrameLayout.LayoutParams
    private val scrim = ColorDrawable(0xFF000000.toInt()).apply { alpha = 0 }
    private val risePx = Choreo.ENTER_RISE_DP * density
    override val view: View

    private var imeExpected = true
    private var imeTargetPx = 0
    private var imeNowPx = 0
    private var navPx = 0

    private val choreographer = Choreographer.getInstance()
    private var enterStartNs = -1L
    private val enterFrame = object : Choreographer.FrameCallback {
        override fun doFrame(frameNs: Long) {
            if (enterStartNs < 0) enterStartNs = frameNs - Springs.FRAME_NS
            val p = Springs.criticallyDamped((frameNs - enterStartNs) / 1e9f, Springs.ENTER_DURATION_S)
            if (Springs.settled(p)) applyEnter(1f) else {
                applyEnter(p)
                choreographer.postFrameCallback(this)
            }
        }
    }

    init {
        field = EditText(context).apply {
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT // no AUTO_CORRECT flag: app names, not prose
            imeOptions = EditorInfo.IME_ACTION_GO
            setHint(R.string.search_hint)
            textSize = 18f
            setTextColor(colors.text)
            setHintTextColor(colors.hint)
            background = rounded(colors.field, 16)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnEditorActionListener { _, id, _ ->
                if (id == EditorInfo.IME_ACTION_GO) {
                    apps.firstOrNull()?.let(session::launch)
                    true
                } else {
                    false
                }
            }
        }
        card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(colors.panel, 28)
            setPadding(dp(12), dp(16), dp(12), dp(16))
            isClickable = true // swallow taps so they don't dismiss
        }
        for (row in 0 until 2) {
            val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (col in 0 until 4) {
                val index = row * 4 + col
                val icon = ImageView(context)
                val label = TextView(context).apply {
                    textSize = 12f
                    setTextColor(colors.text)
                    gravity = Gravity.CENTER_HORIZONTAL
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                val cell = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, dp(6), 0, dp(6))
                    setOnClickListener { apps.getOrNull(index)?.let(session::launch) }
                    addView(icon, LinearLayout.LayoutParams(dp(56), dp(56)))
                    addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
                }
                icons += icon
                labels += label
                r.addView(cell, LinearLayout.LayoutParams(0, dp(88), 1f))
            }
            card.addView(r)
        }
        card.addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })

        val m = dp(Choreo.MARGIN_DP)
        cardParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
            .apply { setMargins(m, m, m, m) }
        view = FrameLayout(context).apply {
            background = scrim
            setOnClickListener { session.hide() }
            addView(card, cardParams)
            setOnApplyWindowInsetsListener { _, insets ->
                imeNowPx = insets.getInsets(WindowInsets.Type.ime()).bottom
                navPx = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                updateAnchor()
                insets
            }
        }
    }

    /** Re-lays out only when the resting position actually changes. */
    private fun updateAnchor() {
        val bottom = dp(Choreo.MARGIN_DP) + Choreo.anchorPx(imeExpected, imeTargetPx, imeNowPx, navPx)
        if (cardParams.bottomMargin != bottom) {
            cardParams.bottomMargin = bottom
            card.layoutParams = cardParams
        }
    }

    private fun applyEnter(p: Float) {
        card.alpha = Choreo.ENTER_ALPHA_FROM + (1f - Choreo.ENTER_ALPHA_FROM) * p
        val s = Choreo.ENTER_SCALE_FROM + (1f - Choreo.ENTER_SCALE_FROM) * p
        card.pivotX = card.width / 2f
        card.pivotY = card.height.toFloat()
        card.scaleX = s
        card.scaleY = s
        card.translationY = (1f - p) * risePx
        scrim.alpha = (Choreo.SCRIM_ALPHA * p * 255).roundToInt()
    }

    override fun show(apps: List<AppEntry>) {
        bind(apps)
        if (field.length() > 0) field.text.clear()
        field.requestFocus()
        imeExpected = true
        imeTargetPx = AppStore.imeHeightPx
        updateAnchor()
        choreographer.removeFrameCallback(enterFrame)
        enterStartNs = -1L
        if (Choreo.motionEnabled()) {
            applyEnter(0f)
            choreographer.postFrameCallback(enterFrame)
        } else {
            applyEnter(1f)
        }
    }

    override fun bind(apps: List<AppEntry>) {
        if (this.apps === apps) return
        this.apps = apps
        for (i in icons.indices) {
            val app = apps.getOrNull(i)
            icons[i].setImageBitmap(app?.icon)
            labels[i].text = app?.label ?: ""
        }
    }

    override fun hide() {
        choreographer.removeFrameCallback(enterFrame)
    }

    override fun onImeStart(showing: Boolean) {
        if (!showing) {
            imeExpected = false
            updateAnchor()
        }
    }

    override fun onImeEnd(showing: Boolean, finalPx: Int) {
        if (showing && finalPx > 0) {
            AppStore.rememberImeHeight(context, finalPx)
            imeTargetPx = finalPx
            updateAnchor()
        }
    }

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }
}
