package com.weighpoint.app.ui

import android.graphics.Paint
import androidx.compose.animation.core.FloatExponentialDecaySpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.weighpoint.core.model.Unit
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

fun shown(tenths: Int): String = "%.1f".format(Locale.ROOT, tenths / 10.0)

/** Reads "82,4" and "82.4" alike. */
fun typedNumber(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()

fun rangeOf(unit: Unit) = unit.tenths(Unit.MIN_KG)..unit.tenths(Unit.MAX_KG)

/** A number to type, which shows [value] whenever it is not being typed in. */
@Composable
fun NumberInput(
    value: String, label: String, onType: (String) -> kotlin.Unit, modifier: Modifier = Modifier, style: TextStyle, decimal: Boolean = true,
    focus: Boolean = false, placeholder: String = "",
) {
    var typing by remember { mutableStateOf<TextFieldValue?>(null) }
    val requester = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    LaunchedEffect(focus) { if (focus) requester.requestFocus() }
    BasicTextField(
        typing ?: TextFieldValue(value),
        { new ->
            if (typing != null) {
                val changed = new.text != typing?.text
                typing = new
                if (changed) onType(new.text)
            }
        },
        modifier.focusRequester(requester).onFocusChanged { typing = if (it.isFocused) TextFieldValue(value, TextRange(0, value.length)) else null }
            .semantics { contentDescription = label },
        textStyle = style.copy(color = Colors.Ink, fontFeatureSettings = "tnum"), singleLine = true, cursorBrush = SolidColor(Colors.Champagne),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { manager.clearFocus() }),
    ) { inner ->
        Box(contentAlignment = if (style.textAlign == TextAlign.Center) Alignment.Center else Alignment.CenterStart) {
            if ((typing?.text ?: value).isEmpty()) Text(placeholder, style = style.copy(color = Colors.Mute))
            inner()
        }
    }
}

/** The big number, the ruler to slide it with, and the button that saves it. */
@Composable
fun WeightEntry(tenths: Int, unit: Unit, button: String, onChange: (Int) -> kotlin.Unit, type: Boolean = false, onSave: () -> kotlin.Unit) {
    val range = rangeOf(unit)
    val manager = LocalFocusManager.current
    // The number is a picture as much as a text, so it keeps its size whatever the system text size is.
    val big = with(LocalDensity.current) { 84.dp.toSp() }
    val small = with(LocalDensity.current) { 22.dp.toSp() }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            NumberInput(
                shown(tenths), "Weight in ${if (unit == Unit.Kg) "kilograms" else "pounds"}",
                { text -> typedNumber(text)?.let { (it * 10).roundToInt() }?.takeIf { it in range }?.let(onChange) },
                Modifier.width(IntrinsicSize.Min).alignByBaseline(), TextStyle(fontSize = big, lineHeight = big, fontWeight = FontWeight.Light, letterSpacing = (-1).sp), focus = type,
            )
            Text(unit.label, Modifier.alignByBaseline().padding(start = 8.dp), color = Colors.Mute, fontSize = small, fontWeight = FontWeight.Light)
        }
        Ruler(tenths, range, unit, { manager.clearFocus() }, onChange)
        Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Glyphs.MINUS, "0.1 less") { onChange((tenths - 1).coerceIn(range)) }
            Btn(button, Modifier.weight(1f), Tone.Main) { manager.clearFocus(); onSave() }
            RoundButton(Glyphs.PLUS, "0.1 more") { onChange((tenths + 1).coerceIn(range)) }
        }
    }
}

@Composable
private fun Ruler(tenths: Int, range: IntRange, unit: Unit, onTouch: () -> kotlin.Unit, onChange: (Int) -> kotlin.Unit) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val gap = with(density) { 11.dp.toPx() }
    var at by remember { mutableFloatStateOf(tenths.toFloat()) }
    var job by remember { mutableStateOf<Job?>(null) }
    val change by rememberUpdatedState(onChange)
    val current by rememberUpdatedState(tenths)

    fun move(to: Float) {
        val old = at.roundToInt()
        at = to.coerceIn(range.first.toFloat(), range.last.toFloat())
        val new = at.roundToInt()
        if (new != old) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); change(new) }
    }
    // The number also changes by typing and with the buttons.
    LaunchedEffect(tenths) {
        if (at.roundToInt() != tenths) {
            job?.cancel()
            if (kotlin.math.abs(at - tenths) < 20) animate(at, tenths.toFloat(), animationSpec = Motion.normal()) { v, _ -> at = v } else at = tenths.toFloat()
        }
    }

    Canvas(
        Modifier.fillMaxWidth().padding(top = 16.dp).height(84.dp).clipToBounds()
            .draggable(
                rememberDraggableState { delta -> move(at - delta / gap) }, Orientation.Horizontal,
                onDragStarted = { job?.cancel(); at = current.toFloat(); onTouch() },
                onDragStopped = { velocity ->
                    job = scope.launch {
                        animateDecay(at, -velocity / gap, FloatExponentialDecaySpec(frictionMultiplier = 3f)) { v, _ -> move(v) }
                        animate(at, at.roundToInt().toFloat()) { v, _ -> at = v }
                    }
                },
            )
            .semantics {
                contentDescription = "Weight ruler"
                stateDescription = "${shown(tenths)} ${unit.label}"
                progressBarRangeInfo = ProgressBarRangeInfo(tenths.toFloat(), range.first.toFloat()..range.last.toFloat())
                setProgress { change(it.roundToInt().coerceIn(range)); true }
            },
    ) {
        val middle = size.width / 2
        val count = ceil(middle / gap).toInt()
        val d = density.density
        drawIntoCanvas { canvas ->
            val b = Brushes(canvas.nativeCanvas, d, d)
            for (t in floor(at).toInt() - count..ceil(at).toInt() + count) {
                if (t !in range) continue
                val x = middle + (t - at) * gap
                val (length, color) = when { t % 10 == 0 -> 44 to Colors.Ink.toArgb(); t % 5 == 0 -> 32 to 0xFF8D8279.toInt(); else -> 22 to 0xFF5D534B.toInt() }
                b.line(x, 4 * d, x, length * d, color, 1.5f)
                if (t % 10 == 0) b.text("${t / 10}", x, 68 * d, Paint.Align.CENTER, size = 14f)
            }
        }
        // Fades out towards the edges of the screen.
        drawRect(Brush.horizontalGradient(0f to Colors.Black, .28f to Color.Transparent, .72f to Color.Transparent, 1f to Colors.Black))
        drawIntoCanvas { Brushes(it.nativeCanvas, d, d).line(middle, 2 * d, middle, 54 * d, Colors.Champagne.toArgb(), 3f) }
    }
}
