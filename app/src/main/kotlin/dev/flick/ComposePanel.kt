package dev.flick

import android.content.Context
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal class ComposePanel(private val context: Context, private val session: FlickSession) : Panel {

    private var apps by mutableStateOf<List<AppEntry>>(emptyList())
    private var showToken by mutableIntStateOf(0)
    private val query = TextFieldState()
    private val colors = PanelColors.of(context)
    private val hint = context.getString(R.string.search_hint)

    /** Entrance progress 0→1. Read only in draw/layer lambdas, so animating it never recomposes or relayouts. */
    private val enter = mutableFloatStateOf(1f)
    private var imeExpected by mutableStateOf(true)
    private var imeTargetPx by mutableIntStateOf(0)

    // Not `Content()`: inside apply{} that name resolves to ComposeView.Content() and recurses forever.
    override val view: View = ComposeView(context).apply { setContent { PanelContent() } }

    override fun show(apps: List<AppEntry>) {
        bind(apps)
        if (query.text.isNotEmpty()) query.clearText()
        imeExpected = true
        imeTargetPx = AppStore.imeHeightPx
        enter.floatValue = if (Choreo.motionEnabled()) 0f else 1f
        showToken++
    }

    override fun bind(apps: List<AppEntry>) {
        if (this.apps !== apps) this.apps = apps
    }

    override fun hide() = Unit

    override fun onImeStart(showing: Boolean) {
        if (!showing) imeExpected = false // keyboard dismissed while open: ride down with it
    }

    override fun onImeEnd(showing: Boolean, finalPx: Int) {
        if (showing && finalPx > 0) {
            AppStore.rememberImeHeight(context, finalPx)
            imeTargetPx = finalPx
        }
    }

    /** Own recomposition scope: a new show re-runs only this, not the whole panel. */
    @Composable
    private fun ShowEffect(focus: FocusRequester) {
        val token = showToken
        LaunchedEffect(token) {
            focus.requestFocus()
            if (enter.floatValue >= 1f) return@LaunchedEffect
            var start = -1L
            while (true) {
                val done = withFrameNanos { frameNs ->
                    // Frame 1 already drew progress 0; time from the vsync before this one.
                    if (start < 0) start = frameNs - Springs.FRAME_NS
                    val p = Springs.criticallyDamped((frameNs - start) / 1e9f, Springs.ENTER_DURATION_S)
                    val settled = Springs.settled(p)
                    enter.floatValue = if (settled) 1f else p
                    settled
                }
                if (done) break
            }
        }
    }

    @Composable
    private fun PanelContent() {
        val panel = remember { Color(colors.panel) }
        val field = remember { Color(colors.field) }
        val textStyle = remember { TextStyle(color = Color(colors.text), fontSize = 18.sp) }
        val hintStyle = remember { TextStyle(color = Color(colors.hint), fontSize = 18.sp) }
        val labelStyle = remember { TextStyle(color = Color(colors.text), fontSize = 12.sp, textAlign = TextAlign.Center) }
        val cursor = remember { SolidColor(Color(colors.accent)) }
        val focus = remember { FocusRequester() }
        val density = LocalDensity.current
        val ime = WindowInsets.ime
        val nav = WindowInsets.navigationBars
        val marginPx = with(density) { Choreo.MARGIN_DP.dp.roundToPx() }
        val risePx = with(density) { Choreo.ENTER_RISE_DP.dp.toPx() }
        // Changes only when the resting position changes (not every keyboard frame), and is read in
        // the placement lambda below, so even then it costs a re-placement, not a recomposition.
        val anchor = remember(density) {
            derivedStateOf { Choreo.anchorPx(imeExpected, imeTargetPx, ime.getBottom(density), nav.getBottom(density)) }
        }

        ShowEffect(focus)

        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(Color.Black, alpha = Choreo.SCRIM_ALPHA * enter.floatValue) }
                .clickable(interactionSource = null, indication = null) { session.hide() },
        ) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .offset { IntOffset(0, -(anchor.value + marginPx)) }
                    .padding(horizontal = Choreo.MARGIN_DP.dp)
                    .graphicsLayer {
                        val p = enter.floatValue
                        alpha = Choreo.ENTER_ALPHA_FROM + (1f - Choreo.ENTER_ALPHA_FROM) * p
                        val s = Choreo.ENTER_SCALE_FROM + (1f - Choreo.ENTER_SCALE_FROM) * p
                        scaleX = s
                        scaleY = s
                        translationY = (1f - p) * risePx
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    }
                    .background(panel, RoundedCornerShape(28.dp))
                    .clickable(interactionSource = null, indication = null) {}
                    .padding(horizontal = 12.dp, vertical = 16.dp),
            ) {
                val list = apps
                for (row in 0 until 2) {
                    Row(Modifier.fillMaxWidth()) {
                        for (col in 0 until 4) {
                            AppCell(list.getOrNull(row * 4 + col), labelStyle, Modifier.weight(1f))
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                BasicTextField(
                    state = query,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    textStyle = textStyle,
                    cursorBrush = cursor,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    // App names, not prose: no autocorrect (also less for the keyboard to set up on open).
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, autoCorrectEnabled = false),
                    onKeyboardAction = { list.firstOrNull()?.let(session::launch) },
                    decorator = { inner ->
                        Box(Modifier.background(field, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 14.dp)) {
                            if (query.text.isEmpty()) BasicText(hint, style = hintStyle)
                            inner()
                        }
                    },
                )
            }
        }
    }

    @Composable
    private fun AppCell(app: AppEntry?, labelStyle: TextStyle, modifier: Modifier) {
        val click = if (app != null) Modifier.clickable { session.launch(app) } else Modifier
        Column(modifier.height(88.dp).then(click).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (app != null) {
                val image = remember(app) { app.icon.asImageBitmap() }
                Image(image, contentDescription = null, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(4.dp))
                BasicText(app.label, style = labelStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
