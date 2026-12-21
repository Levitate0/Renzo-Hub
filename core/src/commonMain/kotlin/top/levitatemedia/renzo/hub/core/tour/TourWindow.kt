package top.levitatemedia.renzo.hub.core.tour

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * The walkthrough's window, shared by both halves: Shiori's
 * onboarding-walkthrough.tsx and Renzo's shell/walkthrough.tsx are the same
 * component (Renzo's is copied from Shiori's), so the Hub keeps one too. Each
 * half supplies its own steps, colours, welcome text and route handling.
 */
data class TourStep(
    val icon: ImageVector,
    val title: String,
    val body: String,
    /** What each control in the highlighted area does. */
    val points: List<String> = emptyList(),
    /** Where the step is shown; the half opens it first. */
    val route: String? = null,
    /** Anchor id to spotlight; when present and on screen the window anchors to it. */
    val target: String? = null,
)

/** The theme colours the window draws with (each half has its own palette object). */
data class TourColors(
    val primary: Color,
    val primaryForeground: Color,
    val card: Color,
    val border: Color,
    val foreground: Color,
    val mutedForeground: Color,
)

/**
 * Bounds of the elements the tour spotlights, in window coordinates — the
 * native stand-in for the web's `data-tour` attributes. Each element that
 * applies [tourAnchor] registers while it is composed; a step whose target is
 * not on screen gets a centred window, exactly as the web does when
 * findTarget() finds nothing.
 */
object TourAnchors {
    const val NAV = "nav"
    const val SEARCH = "search"
    const val ACCOUNT = "account"

    /** One entry per anchored element (two screens can share an id while a transition runs). */
    internal val entries = mutableStateMapOf<Any, Pair<String, Rect>>()

    /** The current step's target, so a screen can scroll it into view. */
    var requested by mutableStateOf<String?>(null)

    fun find(id: String): Rect? =
        entries.values.lastOrNull { it.first == id && it.second.width > 4f && it.second.height > 4f }?.second
}

/** Registers this element as the tour target for [id], and brings it into view when its step comes up. */
fun Modifier.tourAnchor(id: String): Modifier = composed {
    val token = remember { Any() }
    val requester = remember { BringIntoViewRequester() }
    DisposableEffect(id) { onDispose { TourAnchors.entries.remove(token) } }
    if (TourAnchors.requested == id) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { requester.bringIntoView() }
        }
    }
    bringIntoViewRequester(requester).onGloballyPositioned { TourAnchors.entries[token] = id to it.boundsInWindow() }
}

/**
 * Keys for a running tour: Esc and ←/→. A half's root applies [tourKeys] so
 * the window sees them before the screen underneath (the reader / player would
 * otherwise also turn a page or seek).
 */
object TourKeys {
    var onKey: ((KeyEvent) -> Boolean)? = null
        internal set
}

fun Modifier.tourKeys(): Modifier = onPreviewKeyEvent { TourKeys.onKey?.invoke(it) ?: false }

private const val SPOTLIGHT_PAD_DP = 8f // breathing room around a highlighted element
private const val GAP_DP = 12f // between the highlighted element and the window

/**
 * The anchored window: welcome (step 0, [welcome]) then [steps], with the
 * spotlight, the arrow, Skip, "n / total", Back and Next / Get started.
 * The backdrop swallows taps (a stray tap can't end a long tour); Esc and the
 * close button skip. On a TV the arrows move between the window's buttons.
 */
@Composable
fun TourWindow(
    steps: List<TourStep>,
    step: Int,
    onStep: (Int) -> Unit,
    onClose: () -> Unit,
    isTv: Boolean,
    colors: TourColors,
    welcome: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val nextRequester = remember { FocusRequester() }

    val total = steps.size + 1 // +1 welcome
    val current = step.coerceIn(0, total - 1)
    val isWelcome = current == 0
    val isLast = current == total - 1
    val content = if (isWelcome) null else steps[current - 1]

    LaunchedEffect(content) { TourAnchors.requested = content?.target }

    val next = { if (current >= total - 1) onClose() else onStep(current + 1) }
    val back = { onStep(maxOf(0, current - 1)) }

    DisposableEffect(current, total, isTv) {
        TourKeys.onKey = { e ->
            if (e.type != KeyEventType.KeyDown) {
                e.key == Key.Escape || (!isTv && (e.key == Key.DirectionRight || e.key == Key.DirectionLeft))
            } else {
                when {
                    e.key == Key.Escape -> { onClose(); true }
                    isTv -> false
                    e.key == Key.DirectionRight -> { next(); true }
                    e.key == Key.DirectionLeft -> { back(); true }
                    else -> false
                }
            }
        }
        onDispose { TourKeys.onKey = null }
    }

    // The primary action holds focus on every step, so the D-pad (and Enter)
    // starts there. Retried: the step's screen may still be laying out.
    LaunchedEffect(current) {
        repeat(10) {
            withFrameNanos { }
            if (runCatching { nextRequester.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }

    var cardHeightPx by remember { mutableIntStateOf(0) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(Size.Zero) }

    // The target's rect, relative to this overlay. A step's screen may still be
    // opening, so the window waits a moment before settling as centred.
    val target = content?.target
    var settled by remember(current) { mutableStateOf(target == null) }
    LaunchedEffect(current) {
        if (!settled) {
            delay(400)
            settled = true
        }
    }
    val rect = target?.let { TourAnchors.find(it) }?.translate(-origin)

    val marginPx = with(density) { 12.dp.toPx() }
    val padPx = with(density) { SPOTLIGHT_PAD_DP.dp.toPx() }
    val gapPx = with(density) { GAP_DP.dp.toPx() }
    val vw = boxSize.width
    // The overlay spans the whole window; keep the card clear of the status
    // and navigation bars (a tablet's taskbar hid Next on tall targets).
    val insetTop = maxOf(0f, WindowInsets.safeDrawing.getTop(density) - origin.y)
    val vh = boxSize.height - WindowInsets.safeDrawing.getBottom(density)
    val topLimit = marginPx + insetTop
    val cardWidthDp = minOf(400f, (vw / density.density) - 24f).coerceAtLeast(200f)
    val cardWidthPx = with(density) { cardWidthDp.dp.toPx() }
    val h = if (cardHeightPx > 0) cardHeightPx.toFloat() else with(density) { 240.dp.toPx() }

    // Prefer below the target, flip above if it would run off the bottom. A
    // target too tall for either (a whole column) gets the window over its
    // lower edge instead, without an arrow.
    var top = maxOf(topLimit, (vh - h) / 2f)
    var left = maxOf(marginPx, (vw - cardWidthPx) / 2f)
    var arrowX: Float? = null
    var arrowBelowCard = false
    if (rect != null) {
        val below = rect.bottom + gapPx
        val fitsBelow = below + h + marginPx <= vh
        val fitsAbove = rect.top - gapPx - h >= topLimit
        val targetCx = rect.left + rect.width / 2f
        left = minOf(maxOf(marginPx, targetCx - cardWidthPx / 2f), vw - cardWidthPx - marginPx)
        if (!fitsBelow && !fitsAbove) {
            top = maxOf(topLimit, vh - h - marginPx * 2)
        } else {
            top = if (fitsBelow) below else rect.top - gapPx - h
            arrowX = minOf(maxOf(with(density) { 16.dp.toPx() }, targetCx - left), cardWidthPx - with(density) { 16.dp.toPx() })
            arrowBelowCard = !fitsBelow
        }
    }
    val spotlight = rect?.let { Rect(it.left - padPx, it.top - padPx, it.right + padPx, it.bottom + padPx) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                origin = it.positionInWindow()
                boxSize = Size(it.size.width.toFloat(), it.size.height.toFloat())
            },
    ) {
        // Backdrop — dims everything and swallows taps, so a stray tap can't
        // end a long tour or press a button underneath. When a target is
        // spotlit the dimming is drawn by the spotlight canvas instead.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false).consume()
                    }
                }
                .background(if (spotlight == null && settled) Color.Black.copy(alpha = 0.7f) else Color.Transparent),
        )

        if (spotlight != null) {
            val radiusPx = with(density) { 12.dp.toPx() }
            val ringPx = with(density) { 2.dp.toPx() }
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen),
            ) {
                drawRect(Color.Black.copy(alpha = 0.72f))
                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = Offset(spotlight.left, spotlight.top),
                    size = Size(spotlight.width, spotlight.height),
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                    blendMode = BlendMode.Clear,
                )
                drawRoundRect(
                    color = colors.primary.copy(alpha = 0.7f),
                    topLeft = Offset(spotlight.left, spotlight.top),
                    size = Size(spotlight.width, spotlight.height),
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                    style = Stroke(width = ringPx),
                )
            }
        }

        // Arrow pointing at the target (anchored steps only).
        if (arrowX != null) {
            val arrowPx = with(density) { 12.dp.toPx() }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (left + arrowX - arrowPx / 2).toInt(),
                            (if (arrowBelowCard) top + h - arrowPx / 2 else top - arrowPx / 2).toInt(),
                        )
                    }
                    .size(12.dp)
                    .rotate(45f)
                    .background(colors.card)
                    .border(1.dp, colors.border),
            )
        }

        // ── The window ───────────────────────────────────────────────────
        Column(
            modifier = Modifier
                .offset { IntOffset(left.toInt(), top.toInt()) }
                .width(cardWidthDp.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(colors.card)
                .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                .onSizeChanged { cardHeightPx = it.height }
                // The D-pad stays inside the window: the screen underneath is
                // only there to be looked at.
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup(),
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 16.dp)) {
                    if (isWelcome) {
                        welcome()
                    } else if (content != null) {
                        // Icon beside the title keeps the window short enough to
                        // sit clear of the controls it points at.
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 32.dp)) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.primary.copy(alpha = 0.1f)),
                            ) {
                                Icon(content.icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                            }
                            Text(
                                content.title,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.foreground,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                        Text(
                            content.body,
                            fontSize = 14.sp,
                            lineHeight = 22.sp,
                            color = colors.mutedForeground,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                        if (content.points.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
                                content.points.forEach { p ->
                                    Row {
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 8.dp)
                                                .size(4.dp)
                                                .clip(CircleShape)
                                                .background(colors.primary),
                                        )
                                        Text(
                                            p,
                                            fontSize = 14.sp,
                                            lineHeight = 19.sp,
                                            color = colors.mutedForeground,
                                            modifier = Modifier.padding(start = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 12.dp)
                        .size(32.dp)
                        .tourButton(16.dp, colors, isTv, onClose),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Skip", tint = colors.mutedForeground, modifier = Modifier.size(16.dp))
                }
            }

            // ── Footer ───────────────────────────────────────────────────
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.border))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (!isLast) {
                        Text(
                            "Skip",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.mutedForeground,
                            modifier = Modifier.tourButton(6.dp, colors, isTv, onClose).padding(horizontal = 2.dp),
                        )
                    }
                }

                Text("${current + 1} / $total", fontSize = 12.sp, color = colors.mutedForeground)

                // Sized to its buttons: sharing the width with Skip squeezed
                // "Get started" into a column on a phone.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (current > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .tourButton(8.dp, colors, isTv, back)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null, tint = colors.foreground, modifier = Modifier.size(16.dp))
                            Text("Back", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.foreground, modifier = Modifier.padding(start = 4.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.primary)
                            .focusRequester(nextRequester)
                            .tourButton(8.dp, colors, isTv, next)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        if (isLast) {
                            Icon(Icons.Filled.RocketLaunch, contentDescription = null, tint = colors.primaryForeground, modifier = Modifier.size(16.dp))
                            Text("Get started", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.primaryForeground, modifier = Modifier.padding(start = 4.dp))
                        } else {
                            Text("Next", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.primaryForeground)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.primaryForeground, modifier = Modifier.padding(start = 4.dp).size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

/** A window button: clickable (Enter / D-pad centre included) with a focus ring for the remote. */
private fun Modifier.tourButton(radius: Dp, colors: TourColors, ring: Boolean, onClick: () -> Unit): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    this
        .onFocusChanged { focused = it.isFocused }
        // Only the remote needs to see focus; Next always holds it.
        .border(2.dp, if (ring && focused) colors.foreground else Color.Transparent, RoundedCornerShape(radius))
        .clip(RoundedCornerShape(radius))
        .clickable(onClick = onClick)
}
