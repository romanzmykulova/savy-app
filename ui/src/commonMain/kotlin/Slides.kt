@file:OptIn(ExperimentalComposeUiApi::class)

package im.savy.app.ui

import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.backhandler.PredictiveBackHandler
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Where the person is: in which organization, and how deep (one place a line). */
data class Place(val company: String, val path: String) {
    /** null = nothing lies under it. */
    val under get() = if (path.isEmpty()) null else copy(path = path.substringBeforeLast('\n', ""))
}

private const val LONG = 320
private val swift = CubicBezierEasing(0.25f, 0.8f, 0.3f, 1f)

/**
 * The places as pages over one another: a deeper one slides in from the right, the way back slides it out, and a finger on the way back
 * holds the page. A phone told to remove animations shows none.
 */
@Composable
fun Slides(at: SeekableTransitionState<Place>, now: Place, back: () -> Unit, draw: @Composable (Place) -> Unit) {
    val pages = rememberTransition(at, "places"); var held by remember { mutableStateOf<Float?>(null) }
    PredictiveBackHandler(now.under != null) { finger ->
        try { finger.collect { held = it.progress }; back() } catch (e: CancellationException) { throw e } finally { held = null }
    }
    // Not from the edge alone: a finger drawn to the right anywhere takes the page along. What itself moves sideways (a table, a row of filters) comes first.
    val wide = LocalWindowInfo.current.containerSize.width.coerceAtLeast(1); var drawnBy by remember { mutableStateOf(0f) }; var drawnOf by remember { mutableStateOf(now) }; val here by rememberUpdatedState(now); val flick = with(LocalDensity.current) { 500.dp.toPx() }; val leaves by rememberUpdatedState(back)
    val drags = Modifier.draggable(rememberDraggableState { drawnBy += it; held = (drawnBy / wide).takeIf { by -> by > 0f && drawnOf == here } }, Orientation.Horizontal, now.under != null && !quietOf(at, now) || held != null, onDragStarted = { drawnBy = 0f; drawnOf = here }, onDragStopped = { speed -> val far = held ?: 0f; if (far > 0f && drawnOf == here && (speed > flick || far > 0.35f && speed > -flick)) leaves(); held = null })
    val under = now.under; val by = held
    if (by != null && under != null) LaunchedEffect(by) { at.seekTo(by.coerceIn(0f, 1f), under) }
    else LaunchedEffect(now) {
        if (at.currentState != now) {
            // A page that does not arrive is set in its place: nobody stays between two pages.
            withTimeoutOrNull((LONG * (currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f)).toLong() + 1_200) { at.animateTo(now) }
            if (at.currentState != now) at.snapTo(now)
        }
        // Let go before the end: the page comes back.
        else if (at.targetState != now) animate(at.fraction, 0f, animationSpec = tween((at.fraction * LONG).toInt())) { value, _ -> launch { if (value > 0f) at.seekTo(value) else at.snapTo(now) } }
    }
    // While a page moves it takes no press: the second tap of a quick finger was meant for what stood there before.
    // By the clock, not by the movement: whatever becomes of that, the page hears again.
    val moving = pages.currentState != pages.targetState; var quiet by remember { mutableStateOf(false) }; val first = remember { now }
    LaunchedEffect(now) { if (now != first || quiet) { quiet = true; delay(LONG.toLong()); quiet = false } }
    val deaf = if (quiet) Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } } else Modifier
    pages.AnimatedContent(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).then(deaf).then(drags), transitionSpec = { moves(held != null) }) { place ->
        val under = moving && place.path.length < maxOf(pages.currentState.path.length, pages.targetState.path.length)
        val away by transition.animateFloat({ tween(LONG, easing = if (held != null) LinearEasing else swift) }) { if (it == EnterExitState.Visible) 0f else 1f }
        // Drawn over and beside the page, as plain rectangles: a page half seen through, or a shadow of the system's, costs a slow phone every second picture.
        Box(Modifier.fillMaxSize().drawWithContent {
            if (moving && !under) { val wide = 14.dp.toPx(); translate(-wide) { drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.22f)), 0f, wide), size = Size(wide, size.height)) } }
            drawContent()
            if (under && away > 0f) drawRect(Color.Black, alpha = 0.22f * away)
        }.background(MaterialTheme.colorScheme.background)) { draw(place) }
    }
}

/** A page still on its way is not drawn back. */
private fun quietOf(at: SeekableTransitionState<Place>, now: Place) = at.currentState != now

private fun AnimatedContentTransitionScope<Place>.moves(held: Boolean): ContentTransform {
    val from = initialState; val to = targetState; val ease = if (held) LinearEasing else swift
    return when {
        to.company == from.company && to.path.length > from.path.length && to.path.startsWith(from.path) ->
            (slideInHorizontally(tween(LONG, easing = ease)) { it } togetherWith slideOutHorizontally(tween(LONG, easing = ease)) { -it / 4 }).apply { targetContentZIndex = to.path.length.toFloat() }
        to.path.length < from.path.length && from.path.startsWith(to.path) ->
            (slideInHorizontally(tween(LONG, easing = ease)) { -it / 4 } togetherWith slideOutHorizontally(tween(LONG, easing = ease)) { it }).apply { targetContentZIndex = to.path.length.toFloat() }
        // A notice, another organization, signed in or out: no way leads there that a slide could show.
        else -> fadeIn(tween(160)) togetherWith fadeOut(tween(120))
    }
}
