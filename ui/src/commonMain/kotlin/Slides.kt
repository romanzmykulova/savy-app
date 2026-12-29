@file:OptIn(ExperimentalComposeUiApi::class)

package im.savy.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animate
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
import androidx.compose.ui.backhandler.PredictiveBackHandler
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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
    val under = now.under; val by = held
    if (by != null && under != null) LaunchedEffect(by) { at.seekTo(by.coerceIn(0f, 1f), under) }
    else LaunchedEffect(now) {
        if (at.currentState != now) at.animateTo(now)
        // Let go before the end: the page comes back.
        else if (at.targetState != now) animate(at.fraction, 0f, animationSpec = tween((at.fraction * LONG).toInt())) { value, _ -> launch { if (value > 0f) at.seekTo(value) else at.snapTo(now) } }
    }
    pages.AnimatedContent(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer), transitionSpec = { moves(held != null) }) { place ->
        Box(Modifier.fillMaxSize().shadow(if (pages.currentState != pages.targetState) 12.dp else 0.dp).background(MaterialTheme.colorScheme.background)) { draw(place) }
    }
}

private fun AnimatedContentTransitionScope<Place>.moves(held: Boolean): ContentTransform {
    val from = initialState; val to = targetState; val ease = if (held) LinearEasing else swift
    return when {
        to.company == from.company && to.path.length > from.path.length && to.path.startsWith(from.path) ->
            (slideInHorizontally(tween(LONG, easing = ease)) { it } togetherWith slideOutHorizontally(tween(LONG, easing = ease)) { -it / 4 } + fadeOut(tween(LONG), 0.6f)).apply { targetContentZIndex = to.path.length.toFloat() }
        to.path.length < from.path.length && from.path.startsWith(to.path) ->
            (slideInHorizontally(tween(LONG, easing = ease)) { -it / 4 } + fadeIn(tween(LONG), 0.6f) togetherWith slideOutHorizontally(tween(LONG, easing = ease)) { it }).apply { targetContentZIndex = to.path.length.toFloat() }
        // A notice, another organization, signed in or out: no way leads there that a slide could show.
        else -> fadeIn(tween(160)) togetherWith fadeOut(tween(120))
    }
}
