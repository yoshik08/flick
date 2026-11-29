package dev.flick

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.Image
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Open choreography helpers (see CLAUDE.md "Open motion"). */
internal object Choreo {
    /** "Remove animations" / animator scale 0 → no motion, final state on frame 1. */
    fun motionEnabled() = ValueAnimator.areAnimatorsEnabled()

    /** Where the panel's bottom edge rests above the screen bottom, px: above the keyboard's final top. */
    fun anchorPx(imeExpected: Boolean, imeTargetPx: Int, imeNowPx: Int, navPx: Int): Int {
        val ime = if (imeExpected) maxOf(imeTargetPx, imeNowPx) else imeNowPx
        return maxOf(ime, navPx)
    }
}

/**
 * The panel. Built once per session and reused: a show only resets state. Layout (SPEC): the field sits
 * just above the keyboard and results stack upward from it, best match nearest the thumb. Async plugin
 * sections are added ABOVE the Apps rows, so rows the user may be about to tap never move.
 */
internal class SearchPanel(private val context: Context, private val session: FlickSession) : ImeListener {

    private val query = TextFieldState()
    private var showToken by mutableIntStateOf(0)
    private var design by mutableStateOf(Design.current(context))
    private var palette by mutableStateOf(design.palette(context))
    private var suggestions by mutableStateOf(SearchIndex.suggestions)
    private var indexTick by mutableIntStateOf(0)
    private var iconTick by mutableIntStateOf(0)
    @android.annotation.SuppressLint("DiscouragedApi", "InternalInsetResource")
    private val statusBarPx = context.resources.run {
        getIdentifier("status_bar_height", "dimen", "android").let { if (it != 0) getDimensionPixelSize(it) else 0 }
    }
    /** Plugin sections, tagged with the query and show they belong to. Rendered only for the current text. */
    private class PluginResult(val query: String, val token: Int, val sections: List<Section>)
    private var pluginResult by mutableStateOf<PluginResult?>(null)
    /** Installed Ask AI apps (empty when the feature is off). Same instance until the set changes. */
    private var aiTargets by mutableStateOf<List<AiTarget>>(emptyList())
    /**
     * The one decision for the Ask AI card (vNext): field non-blank AND a target available. Both the
     * reserved height and the card itself read this, and it changes only when the Boolean flips, so typing
     * letter by letter never remeasures the outer layout. Blank → zero height, whole row and spacer back.
     */
    private val showAi = derivedStateOf { showAskAi(query.text, aiTargets.isNotEmpty()) }
    private var indexState by mutableStateOf(SearchIndex.state)
    var blurAvailable by mutableStateOf(false)

    /** Where each visible app icon is (read only on tap/Go, for the icon-origin launch). */
    private val anchors = IconAnchors()
    /** Go pressed while this query's plugins were still running: act when they answer (≤ deadline). */
    private var pendingGo: String? = null
    private var entranceJob: Job? = null
    private var springBack: Job? = null

    /** Entrance progress 0→1 and swipe-down offset (px). Read only in draw/layer lambdas. */
    private val enter = mutableFloatStateOf(1f)
    private val drag = mutableFloatStateOf(0f)
    private var imeExpected by mutableStateOf(true)
    private var imeTargetPx by mutableIntStateOf(0)

    /** Marks each user keystroke for T_key (runs synchronously as the edit arrives). */
    private val keyProbe = InputTransformation { Perf.onKey() }

    val enterProgress: Float get() = enter.floatValue
    val currentDesign: Design get() = design

    // The dim is a plain View background behind the panel: it changes only during the entrance, so typing
    // never redraws the full screen.
    private val scrim = ColorDrawable(android.graphics.Color.BLACK).apply { alpha = 0 }
    private var scrimMax = 0f

    // Not `Content()`: inside apply{} that name resolves to ComposeView.Content() and recurses forever.
    private val compose = ComposeView(context).apply { setContent { PanelContent() } }

    @android.annotation.SuppressLint("ClickableViewAccessibility") // the click listener below serves a11y
    val view: View = FrameLayout(context).apply {
        background = scrim
        // Outside the panel: gone the moment the finger lands, not on release (nothing out there to drag).
        // Only touches the panel doesn't consume reach this view.
        setOnTouchListener { _, e ->
            if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) session.close()
            true
        }
        setOnClickListener { session.close() } // accessibility "double-tap to activate"
        addView(compose, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
    }

    private fun applyScrim(p: Float) {
        scrim.alpha = (scrimMax * p * 255).roundToInt()
    }

    fun show() {
        val d = Design.current(context)
        if (d.id != design.id) design = d
        val p = d.palette(context)
        if (p !== palette) palette = p
        val s = SearchIndex.suggestions
        if (s !== suggestions) suggestions = s
        syncAi()
        if (indexState != SearchIndex.state) indexState = SearchIndex.state
        if (query.text.isNotEmpty()) query.clearText()
        if (pluginResult != null) pluginResult = null
        pendingGo = null
        drag.floatValue = 0f
        imeExpected = true
        imeUp = false
        imeTargetPx = SearchIndex.imeHeightPx
        enter.floatValue = if (Choreo.motionEnabled()) 0f else 1f
        scrim.color = p.scrim.toArgb()
        // Without blur (battery saver, or a solid design) the background needs a stronger dim to stay calm.
        scrimMax = if (blurAvailable || d.blurDp.value == 0f) p.scrimAlpha else minOf(0.7f, p.scrimAlpha * 1.8f)
        applyScrim(enter.floatValue)
        showToken++
    }

    /**
     * Reset now, while the window is hidden, so the next show's first frame has nothing to recompose, and
     * drop what the next instant open doesn't need (plugin results; in-flight plugin work).
     */
    fun hide() {
        PluginRunner.cancel()
        // Per-show effects end with the show: the entrance spring and a drag spring-back stop driving a
        // hidden window, and a pending Go can't fire into the next open.
        entranceJob?.cancel()
        springBack?.cancel()
        pendingGo = null
        if (query.text.isNotEmpty()) query.clearText()
        if (pluginResult != null) pluginResult = null
        enter.floatValue = 1f
        drag.floatValue = 0f
        imeUp = false
    }

    /** A show while already visible: keep everything, just make sure the field has focus (keyboard). */
    fun refocus() {
        refocusToken++
    }

    private var refocusToken by mutableIntStateOf(0)

    /** Results scroll; 0 = the best match, next to the field. */
    private val resultsScroll = ScrollState(0)

    fun onIndexChanged() {
        suggestions = SearchIndex.suggestions
        if (indexState != SearchIndex.state) indexState = SearchIndex.state
        syncAi()
        indexTick++
    }

    fun onAiChanged() = syncAi()

    private fun syncAi() {
        val ai = AskAi.current()
        if (ai !== aiTargets) aiTargets = ai
    }

    fun onIconsLoaded() {
        iconTick++
    }

    /**
     * The keyboard finished opening during this show. Only then does a keyboard hide mean "the user
     * pressed back": an open that never got its keyboard (a cancelled IME show) must not close Flick.
     */
    private var imeUp = false

    override fun onImeStart(showing: Boolean) {
        if (showing) return
        // One back = gone. Before v1.1 the first back only dropped the keyboard and a second closed Flick.
        if (imeUp) session.close() else imeExpected = false // keyboard never fully up: ride down with it
    }

    override fun onImeEnd(showing: Boolean, finalPx: Int) {
        if (showing && finalPx > 0) {
            SearchIndex.rememberImeHeight(finalPx)
            imeTargetPx = finalPx
            imeUp = true
        } else if (finalPx == 0 && imeUp) {
            // Predictive back drives the keyboard down as one controlled animation: close when it lands.
            session.close()
        }
    }

    /** This query's plugin sections, or null while they're still running (only when plugins are on). */
    private fun sectionsFor(q: String): List<Section>? {
        val r = pluginResult
        return when {
            r != null && r.query == q && r.token == showToken -> r.sections
            PluginRegistry.enabled.isEmpty() -> emptyList()
            else -> null
        }
    }

    /** The current query's primary action (Primary.choose): what's highlighted, and what Go does. */
    private fun choose(q: String, apps: List<Hit>, calc: String?, sections: List<Section>?): Primary<AiTarget, Hit> =
        Primary.choose(
            calc = calc,
            topApp = apps.firstOrNull(),
            optionalHit = sections?.firstOrNull { it.hits.isNotEmpty() }?.hits?.firstOrNull(),
            pluginsPending = sections == null,
            ai = aiTargets.firstOrNull(),
        )

    /**
     * Enter / Go (hardware Enter and the keyboard's Go both land here). Computed from the CURRENT text with
     * the same rule as the highlight, so it can only do what the panel shows for this query; plugin rows
     * from an earlier query are never considered.
     */
    private fun launchTop() {
        val q = query.text.toString()
        if (q.isBlank()) return
        val apps = AppsPlugin.search(q, appLimit())
        val calc = if (Features.calculator) Calc.eval(q) else null
        when (val c = choose(q, apps, calc, sectionsFor(q))) {
            is Primary.Calc -> copyResult(c.result)
            is Primary.App -> c.hit.app?.let { launchAppFromIcon(it) } ?: c.hit.action(session)
            is Primary.Optional -> c.hit.action(session)
            is Primary.Ask -> AskAi.ask(session, c.target, q)
            Primary.Pending -> pendingGo = q // fires from onPlugins if the text is still q
            Primary.None -> {}
        }
    }

    private fun appLimit() = if (PluginRegistry.enabled.isEmpty()) 6 else 4

    /** Main thread: this query's plugins answered. */
    private fun onPlugins(q: String, token: Int, sections: List<Section>) {
        if (token != showToken || q != query.text.toString()) return // stale: another query or another show
        pluginResult = PluginResult(q, token, sections)
        if (pendingGo == q) {
            pendingGo = null
            launchTop()
        }
    }

    private fun launchAppFromIcon(app: AppEntry, anchorKey: String = app.key) {
        session.launchApp(app, anchors.boundsInWindow(anchorKey))
    }

    /** A row built for [rowQuery] acts only if the field still says that (a tap can land a frame late). */
    private fun current(rowQuery: String?) = rowQuery == null || rowQuery == query.text.toString()

    private fun copyResult(result: String) {
        AskAi.copy(context, result) // Android shows its own "Copied" confirmation
        session.close()
    }

    // ---- Composables ----

    @Composable
    private fun ShowEffect(focus: FocusRequester) {
        val token = showToken
        val again = refocusToken
        LaunchedEffect(again) { if (again > 0) focus.requestFocus() }
        LaunchedEffect(token) {
            entranceJob = coroutineContext[Job]
            focus.requestFocus()
            if (enter.floatValue >= 1f) return@LaunchedEffect
            var start = -1L
            val duration = design.enterDurationS
            while (true) {
                val done = withFrameNanos { frameNs ->
                    // Frame 1 already drew progress 0; time from the vsync before this one.
                    if (start < 0) start = frameNs - Springs.FRAME_NS
                    val p = Springs.criticallyDamped((frameNs - start) / 1e9f, duration)
                    val settled = Springs.settled(p)
                    enter.floatValue = if (settled) 1f else p
                    applyScrim(enter.floatValue)
                    session.setBlurFraction(enter.floatValue)
                    settled
                }
                if (done) break
            }
        }
    }

    @Composable
    private fun QueryEffect() {
        LaunchedEffect(Unit) {
            snapshotFlow { query.text.toString() }.collect { q ->
                if (pendingGo != null && pendingGo != q) pendingGo = null // edited since Go: drop it
                if (resultsScroll.value != 0) resultsScroll.scrollTo(0) // new text: its best match must be visible
                // No plugins on (the default): nothing to run and no state to write, so a keystroke stays one
                // recomposition. Otherwise every delivery is tagged with its query and show.
                if (PluginRegistry.enabled.isEmpty() || q.isBlank()) return@collect
                val token = showToken
                PluginRunner.search(q) { forQuery, sections -> onPlugins(forQuery, token, sections) }
            }
        }
    }

    @Composable
    private fun PanelContent() {
        val d = design
        val pal = palette
        val density = LocalDensity.current
        val ime = WindowInsets.ime
        val nav = WindowInsets.navigationBars
        val marginPx = with(density) { d.margin.roundToPx() }
        val risePx = with(density) { d.enterRise.toPx() }
        // v1.1: a shorter pull or a lighter flick is enough (was 96 dp / 1200 dp/s).
        val dismissPx = with(density) { 72.dp.toPx() }
        val flingPx = with(density) { 800.dp.toPx() }
        // Changes only when the resting position changes, read in the placement lambda (no recomposition).
        val anchor = remember(density) {
            derivedStateOf { Choreo.anchorPx(imeExpected, imeTargetPx, ime.getBottom(density), nav.getBottom(density)) }
        }
        // Results may grow up to just below the status bar. Uses the resting keyboard height, not the live
        // per-frame inset, so it doesn't recompose during the keyboard animation.
        val windowPx = LocalWindowInfo.current.containerSize.height
        // The session window (TYPE_VOICE_INTERACTION) sits ABOVE the status bar, so it gets no status-bar inset
        // (measured on the Nord 4: 0, the card ran under the clock/punch-hole). Fall back to the cutout and the
        // system's status_bar_height (121 px there), read once.
        val topPx = maxOf(WindowInsets.statusBars.getTop(density), WindowInsets.displayCutout.getTop(density), statusBarPx) +
            with(density) { 16.dp.roundToPx() }
        val restPx = maxOf(imeTargetPx, nav.getBottom(density))
        val ai = showAi.value // recomposes this scope only when the card appears or disappears
        val aiPx = if (ai) with(density) { (d.aiBarHeight + d.gap).roundToPx() } else 0
        val fieldPx = with(density) { (d.fieldHeight + d.gap).roundToPx() } + aiPx
        val maxCard = with(density) { (windowPx - restPx - marginPx - fieldPx - topPx).coerceAtLeast(0).toDp() }
        val focus = remember { FocusRequester() }
        val scope = rememberCoroutineScope()

        ShowEffect(focus)
        QueryEffect()

        // Every clickable in the panel gets the instant press highlight instead of the grey debug overlay.
        val press = remember(pal) { PressIndication(pal.pressed) }
        CompositionLocalProvider(LocalIndication provides press) {
        // This ComposeView covers only the panel plus the space below it (keyboard area), not the whole
        // screen: typing re-records Compose's root, and HWUI redraws exactly that view's bounds.
        Column(
                Modifier
                    .fillMaxWidth()
                    // Hardware Enter launches the top hit (otherwise Compose would "click" whichever row has focus).
                    .onPreviewKeyEvent { e ->
                        if (e.key == Key.Enter || e.key == Key.NumPadEnter) {
                            if (e.type == KeyEventType.KeyUp) launchTop()
                            true
                        } else {
                            false
                        }
                    }
                    // Reserve the resting gap below the panel; read in the layout phase (no recomposition).
                    .layout { measurable, constraints ->
                        val p = measurable.measure(constraints)
                        layout(p.width, p.height + anchor.value + marginPx) { p.place(0, 0) }
                    }
                    .padding(horizontal = d.margin)
                    .graphicsLayer {
                        val p = enter.floatValue
                        alpha = d.enterAlphaFrom + (1f - d.enterAlphaFrom) * p
                        val s = d.enterScaleFrom + (1f - d.enterScaleFrom) * p
                        scaleX = s
                        scaleY = s
                        translationY = (1f - p) * risePx + drag.floatValue
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    }
                    .pointerInput(Unit) {
                        // Swipe down to dismiss: follows the finger; releases past 96 dp or flung fast close,
                        // otherwise it springs back carrying the release velocity (Apple: keep momentum).
                        val tracker = VelocityTracker()
                        detectVerticalDragGestures(
                            onDragStart = { springBack?.cancel(); tracker.resetTracking() },
                            onVerticalDrag = { change, dy ->
                                tracker.addPosition(change.uptimeMillis, change.position)
                                drag.floatValue = (drag.floatValue + dy).coerceAtLeast(0f)
                                change.consume()
                            },
                            onDragEnd = {
                                val v = tracker.calculateVelocity().y
                                if (drag.floatValue > dismissPx || v > flingPx) {
                                    session.close()
                                } else {
                                    springBack = scope.launch { springDragBack(v) }
                                }
                            },
                            onDragCancel = { springBack = scope.launch { springDragBack(0f) } },
                        )
                    },
            ) {
                ResultsCard(d, pal, maxCard)
                Spacer(Modifier.height(d.gap))
                if (ai) {
                    AskAiBar(aiTargets, d, pal)
                    Spacer(Modifier.height(d.gap))
                }
                SearchField(d, pal, focus)
            }
        }
    }

    private suspend fun springDragBack(velocityPxPerS: Float) {
        val x0 = drag.floatValue
        var start = -1L
        while (true) {
            val done = withFrameNanos { t ->
                if (start < 0) start = t
                val x = Springs.criticallyDampedFrom(x0, velocityPxPerS, (t - start) / 1e9f, Springs.DRAG_BACK_DURATION_S)
                val settled = kotlin.math.abs(x) < 0.5f
                drag.floatValue = if (settled) 0f else x.coerceAtLeast(0f)
                settled
            }
            if (done) break
        }
    }

    @Composable
    private fun ResultsCard(d: Design, pal: Palette, maxHeight: Dp) {
        // The card recomposes only when the field flips blank/non-blank; per keystroke only Results does.
        val blank by remember { derivedStateOf { query.text.isBlank() } }
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .clip(RoundedCornerShape(d.panelRadius))
                .background(pal.panel)
                .clickable(interactionSource = null, indication = null) {},
        ) {
            if (blank) SuggestionGrid(d, pal) else Results(d, pal)
        }
    }

    @Composable
    private fun SuggestionGrid(d: Design, pal: Palette) {
        val list = suggestions
        val haptic = LocalHapticFeedback.current
        val label = remember(d, pal) { TextStyle(color = pal.text, fontSize = d.labelSize, textAlign = TextAlign.Center) }
        if (list.isEmpty() && indexState != SearchIndex.State.READY) {
            // Recoverable instead of an empty grid: the index retries by itself (and on the next show).
            val msg = if (indexState == SearchIndex.State.FAILED) "Couldn't load your apps. Retrying…" else "Loading your apps…"
            BasicText(msg, style = label.copy(color = pal.secondary), modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp))
            return
        }
        Column(Modifier.padding(horizontal = d.panelPadding / 2, vertical = d.panelPadding)) {
            for (row in 0 until 2) {
                Row(Modifier.fillMaxWidth()) {
                    for (col in 0 until 4) {
                        val e = list.getOrNull(row * 4 + col)
                        val click = if (e != null) {
                            Modifier.combinedClickable(onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); session.appInfo(e) }) { launchAppFromIcon(e) }
                        } else {
                            Modifier
                        }
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(d.rowRadius)).then(click).padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (e != null) {
                                AppIcon(e, d.gridIcon, d, pal, anchorKey = e.key)
                                Spacer(Modifier.height(6.dp))
                                BasicText(e.label, style = label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
                            } else {
                                Spacer(Modifier.height(d.gridIcon + 24.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Results(d: Design, pal: Palette) {
        val q = query.text.toString()
        val tick = indexTick
        val apps = remember(q, tick) { AppsPlugin.search(q, appLimit()) }
        val calc = if (Features.calculator) remember(q) { Calc.eval(q) } else null
        // Only sections delivered for THIS text (and this show) are drawn; an earlier query's rows vanish
        // with the keystroke instead of staying tappable.
        val sections = sectionsFor(q)
        val others = sections.orEmpty()
        val primary = choose(q, apps, calc, sections)
        val highlighted: Hit? = when (primary) {
            is Primary.App -> primary.hit
            is Primary.Optional -> primary.hit
            else -> null
        }
        val styles = remember(d, pal) { RowStyles(d, pal) }
        // Scrolling is enabled only when the rows overflow. An enabled scroller reports "waiting for slop" to
        // every clickable inside it, and Compose then holds each row's press highlight for the 100 ms tap
        // timeout; disabled, the highlight lands in the same frame as the finger. (maxValue is Int.MAX_VALUE
        // until first measured: treating that as "fits" avoids a second composition on the first keystroke.)
        val scroll = resultsScroll
        Column(
            Modifier.verticalScroll(scroll, enabled = scroll.maxValue in 1 until Int.MAX_VALUE, reverseScrolling = true).padding(d.panelPadding / 2),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Furthest from the thumb first: later plugin sections, then earlier ones, then Apps.
            // The highlighted row is exactly what Go does (Primary.choose); every non-app row is bound to the
            // query it was built for.
            for (section in others.asReversed()) {
                key(section.pluginId) { Header(section.title, styles) }
                for (hit in section.hits.asReversed()) key(hit.key) { ResultRow(hit, top = hit === highlighted, d, pal, styles, rowQuery = q) }
            }
            if (apps.isNotEmpty()) {
                if (others.isNotEmpty()) key("apps") { Header(AppsPlugin.title, styles) }
                // key(): a row that survives a keystroke keeps its composition and is skipped.
                apps.asReversed().forEach { hit -> key(hit.key) { ResultRow(hit, top = hit === highlighted, d, pal, styles) } }
            }
            when (primary) {
                is Primary.Calc -> key("calc") {
                    // Nearest the field. Tap or Enter copies the result.
                    ResultRow(Hit("calc", primary.result, subtitle = "Tap to copy", glyph = R.drawable.g_calc) { copyResult(primary.result) }, top = true, d, pal, styles, styles.answer, rowQuery = q)
                }
                is Primary.Ask -> key("ask") {
                    // Nothing to launch: the highlighted row is what Go does, ask the first AI app.
                    val ai = primary.target
                    val hit = Hit(
                        "ask", "Ask ${ai.provider.name}", subtitle = "“${q.trim()}”", app = ai.app,
                        onLongPress = { s -> AskAi.copyAndOpen(s, ai, q) },
                    ) { s -> AskAi.ask(s, ai, q) }
                    ResultRow(hit, top = true, d, pal, styles, rowQuery = q, anchorKey = "ask")
                }
                Primary.None -> BasicText(
                    // An index that isn't loaded yet is not "no match".
                    if (SearchIndex.apps.isEmpty() && indexState != SearchIndex.State.READY) "Still loading your apps…" else "No apps match “$q”",
                    style = styles.subtitle,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                )
                else -> {} // App/Optional rows above; Pending: this query's plugins are still answering
            }
        }
    }

    private class RowStyles(d: Design, pal: Palette) {
        val title = TextStyle(color = pal.text, fontSize = d.titleSize, fontWeight = d.titleWeight)
        val subtitle = TextStyle(color = pal.secondary, fontSize = d.subtitleSize, textAlign = TextAlign.Center)
        val subtitleStart = TextStyle(color = pal.secondary, fontSize = d.subtitleSize)
        val header = TextStyle(color = pal.secondary, fontSize = d.headerSize, letterSpacing = d.headerTracking)
        /** Calculator answer: the hero of its row, tabular figures. */
        val answer = TextStyle(color = pal.text, fontSize = d.answerSize, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
    }

    @Composable
    private fun Header(title: String, s: RowStyles) {
        BasicText(title.uppercase(), style = s.header, modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 2.dp))
    }

    @Composable
    private fun ResultRow(
        hit: Hit, top: Boolean, d: Design, pal: Palette, s: RowStyles, titleStyle: TextStyle = s.title,
        rowQuery: String? = null, anchorKey: String? = hit.app?.key,
    ) {
        val app = hit.app
        val haptic = LocalHapticFeedback.current
        // App rows launch from their icon; anything else runs its own action. Query-bound rows check first.
        val tap = {
            if (current(rowQuery)) {
                if (app != null && rowQuery == null) launchAppFromIcon(app) else hit.action(session)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(d.rowHeight)
                .clip(RoundedCornerShape(d.rowRadius))
                .background(if (top) pal.selected else Color.Transparent)
                .then(
                    if (app != null || hit.onLongPress != null) {
                        Modifier.combinedClickable(
                            onLongClick = {
                                if (current(rowQuery)) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val long = hit.onLongPress
                                    if (long != null) long(session) else if (app != null) session.appInfo(app)
                                }
                            },
                            onClick = tap,
                        )
                    } else {
                        Modifier.clickable(onClick = tap)
                    },
                )
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (app != null) AppIcon(app, d.rowIcon, d, pal, anchorKey) else GlyphTile(hit.glyph, d.rowIcon, d, pal)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(hit.title, style = titleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (hit.subtitle != null) BasicText(hit.subtitle, style = s.subtitleStart, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            for (a in hit.secondary) {
                Box(Modifier.size(48.dp).clip(CircleShape).clickable { if (current(rowQuery)) a.run(session) }, contentAlignment = Alignment.Center) {
                    Glyph(a.glyph, 22.dp, pal.accent)
                }
            }
        }
    }

    @Composable
    private fun AppIcon(e: AppEntry, size: Dp, d: Design, pal: Palette, anchorKey: String? = null) {
        // Only a placeholder listens for icon arrivals; present icons never recompose for others' loads.
        val bmp = IconCache.get(e) ?: run { iconTick; IconCache.get(e) }
        // Registers on attach only (no per-layout callback): the icon-origin launch reads it on tap.
        val anchor = if (anchorKey != null) remember(anchorKey) { anchors.modifier(anchorKey) } else Modifier
        if (bmp == null) {
            SideEffect { IconCache.request(e) }
            Box(Modifier.size(size).then(anchor).clip(RoundedCornerShape(size * d.iconRadiusFraction)).background(pal.field))
        } else {
            val image = remember(bmp) { bmp.asImageBitmap() }
            Image(image, contentDescription = null, modifier = Modifier.size(size).then(anchor))
        }
    }

    @Composable
    private fun GlyphTile(glyph: Int, size: Dp, d: Design, pal: Palette) {
        Box(Modifier.size(size).clip(RoundedCornerShape(size * d.iconRadiusFraction)).background(pal.field), contentAlignment = Alignment.Center) {
            if (glyph != 0) Glyph(glyph, size * 0.55f, pal.text)
        }
    }

    @Composable
    private fun Glyph(id: Int, size: Dp, tint: Color) {
        val filter = remember(tint) { ColorFilter.tint(tint) }
        Image(painterResource(id), contentDescription = null, modifier = Modifier.size(size), colorFilter = filter)
    }

    /**
     * Ask AI: its own card between the results and the field, one tap from the thumb. Tap = send the typed
     * query to that app (or just open it when the field is empty); long-press = copy the query and open.
     * Reads no query state in composition, so typing never recomposes it.
     */
    @Composable
    private fun AskAiBar(targets: List<AiTarget>, d: Design, pal: Palette) {
        val haptic = LocalHapticFeedback.current
        val label = remember(d, pal) { TextStyle(color = pal.text, fontSize = d.titleSize, fontWeight = d.titleWeight) }
        Row(
            Modifier
                .fillMaxWidth()
                .height(d.aiBarHeight)
                .clip(RoundedCornerShape(d.fieldRadius))
                .background(pal.panel)
                .clickable(interactionSource = null, indication = null) {}
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(R.drawable.g_sparkle, 20.dp, pal.accent)
            Spacer(Modifier.width(10.dp))
            BasicText("Ask AI", style = label, maxLines = 1, modifier = Modifier.weight(1f))
            for (t in targets) {
                key(t.provider.pkg) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    AskAi.copyAndOpen(session, t, query.text.toString(), anchors.boundsInWindow("ai:${t.provider.pkg}"))
                                },
                            ) { AskAi.ask(session, t, query.text.toString(), anchors.boundsInWindow("ai:${t.provider.pkg}")) }
                            .semantics { contentDescription = "Ask ${t.provider.name}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(t.app, d.aiIcon, d, pal, anchorKey = "ai:${t.provider.pkg}")
                    }
                }
            }
        }
    }

    @Composable
    private fun SearchField(d: Design, pal: Palette, focus: FocusRequester) {
        val textStyle = remember(d, pal) { TextStyle(color = pal.text, fontSize = d.fieldSize) }
        val hintStyle = remember(d, pal) { TextStyle(color = pal.secondary, fontSize = d.fieldSize) }
        val cursor = remember(pal) { SolidColor(pal.accent) }
        val hint = remember { context.getString(R.string.search_hint) }
        // Recomposes the decorator only when the field flips empty/non-empty, not on every keystroke.
        val empty by remember { derivedStateOf { query.text.isEmpty() } }
        BasicTextField(
            state = query,
            modifier = Modifier.fillMaxWidth().height(d.fieldHeight).focusRequester(focus),
            textStyle = textStyle,
            cursorBrush = cursor,
            lineLimits = TextFieldLineLimits.SingleLine,
            inputTransformation = keyProbe,
            // App names, not prose: no autocorrect (also less for the keyboard to set up on open).
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, autoCorrectEnabled = false),
            onKeyboardAction = { launchTop() },
            decorator = { inner ->
                Row(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(d.fieldRadius)).background(pal.field).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(R.drawable.g_search, 20.dp, pal.secondary)
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) {
                        if (empty) BasicText(hint, style = hintStyle, maxLines = 1)
                        inner()
                    }
                }
            },
        )
    }
}

/**
 * Press feedback with zero latency and zero animation: the highlight is drawn in the frame the press
 * lands and removed in the frame it lifts. No ripple, no fade (a fade still running when the panel
 * hides on launch is wasted GPU work). Draws behind the row's content, inside the row's clip.
 */
internal class PressIndication(private val color: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource, color)
    override fun equals(other: Any?) = other is PressIndication && other.color == color
    override fun hashCode() = color.hashCode()

    private class Node(private val source: InteractionSource, private val color: Color) : Modifier.Node(), DrawModifierNode {
        private var presses = 0

        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.collect { i ->
                    when (i) {
                        is PressInteraction.Press -> presses++
                        is PressInteraction.Release, is PressInteraction.Cancel -> presses = maxOf(0, presses - 1)
                        else -> return@collect
                    }
                    invalidateDraw()
                }
            }
        }

        override fun onDetach() {
            presses = 0
        }

        override fun ContentDrawScope.draw() {
            if (presses > 0) drawRect(color)
            drawContent()
        }
    }
}
