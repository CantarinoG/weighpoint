package com.weighpoint.app.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** Calm movement: quick to start, slow to settle, never bouncing. Compose skips it all when the phone has animations off. */
object Motion {
    const val QUICK = 180
    const val NORMAL = 300

    fun <T> normal() = tween<T>(NORMAL, easing = FastOutSlowInEasing)

    /** The old content fades out while the new one drifts in from the side it lives on. */
    fun drift(forward: Boolean): ContentTransform {
        val side = if (forward) 1 else -1
        return (fadeIn(tween(NORMAL, delayMillis = 60)) + slideInHorizontally(normal()) { side * it / 8 }) togetherWith
            (fadeOut(tween(QUICK)) + slideOutHorizontally(normal()) { -side * it / 8 })
    }

    fun swap(): ContentTransform = fadeIn(tween(NORMAL, delayMillis = 60)) togetherWith fadeOut(tween(QUICK))
}

@Composable
fun fading(color: Color): Color = animateColorAsState(color, tween(Motion.QUICK), label = "color").value

/** Opens and closes in place, pushing what is below it. */
@Composable
fun Expanding(visible: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = AnimatedVisibility(
    visible, enter = expandVertically(Motion.normal()) + fadeIn(Motion.normal()), exit = shrinkVertically(Motion.normal()) + fadeOut(tween(Motion.QUICK)),
) { Column(modifier, content = content) }

/** Keeps a screen that is on its way out from taking touches. */
fun Modifier.ignoreTouches(ignore: Boolean) = if (!ignore) this else pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
}
