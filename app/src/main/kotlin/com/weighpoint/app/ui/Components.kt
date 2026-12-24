package com.weighpoint.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun parse(data: String): Path = PathParser().parsePathString(data).toPath()

@Composable
fun Glyph(data: String, color: Color = Colors.Champagne, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    val path = remember(data) { parse(data) }
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, Offset.Zero) {
            drawPath(path, color, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

enum class Tone { Main, Plain, Quiet }

@Composable
fun Btn(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.Plain, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val background = when (tone) { Tone.Main -> Colors.Champagne; Tone.Plain -> Colors.Pill; Tone.Quiet -> Color.Transparent }
    val color = when {
        danger -> Colors.Fail
        tone == Tone.Main -> Colors.OnChampagne
        tone == Tone.Quiet -> Colors.Mute
        else -> Colors.Ink
    }
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) .97f else 1f, tween(Motion.QUICK), label = "press")
    Box(
        modifier.graphicsLayer { scaleX = press; scaleY = press }.heightIn(min = 50.dp).clip(RoundedCornerShape(25.dp)).background(background.copy(alpha = background.alpha * if (enabled) 1f else .5f))
            .clickable(touch, LocalIndication.current, enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = color, fontWeight = if (tone == Tone.Main) FontWeight.Medium else FontWeight.Normal, textAlign = TextAlign.Center) }
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, align: TextAlign? = null) =
    Text(text, modifier, color = Colors.Mute, fontSize = 14.sp, lineHeight = 20.sp, textAlign = align)

@Composable
fun Title(text: String, size: TextUnit = 28.sp, modifier: Modifier = Modifier, align: TextAlign? = null) =
    Text(text, modifier, fontSize = size, lineHeight = size * 1.15f, textAlign = align)

@Composable
fun Section(text: String) = Text(text, Modifier.padding(top = 30.dp, bottom = 10.dp), fontSize = 18.sp)

@Composable
fun Hairline() = Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Hair))

@Composable
fun Header(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.offset(x = (-12).dp).size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack)
                .semantics { contentDescription = "Back" },
            contentAlignment = Alignment.Center,
        ) { Glyph(Glyphs.BACK, size = 26.dp) }
        Text(title, Modifier.weight(1f), fontSize = 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun TextAction(text: String, color: Color = Colors.Ink, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = fading(color)) }
}

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, label: String? = null, placeholder: String = "",
    minLines: Int = 1, singleLine: Boolean = minLines == 1, keyboard: KeyboardOptions = KeyboardOptions.Default,
    actions: KeyboardActions = KeyboardActions.Default, visual: VisualTransformation = VisualTransformation.None,
) {
    Column(modifier) {
        if (label != null) FieldLabel(label)
        BasicTextField(
            value, onChange,
            Modifier.fillMaxWidth().semantics { contentDescription = label ?: placeholder },
            textStyle = TextStyle(color = Colors.Ink, fontSize = 16.sp, lineHeight = 22.sp),
            cursorBrush = SolidColor(Colors.Champagne), minLines = minLines, singleLine = singleLine,
            keyboardOptions = keyboard, keyboardActions = actions, visualTransformation = visual,
        ) { inner ->
            Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Colors.Pill).padding(14.dp)) {
                if (value.isEmpty()) Text(placeholder, color = Colors.Mute.copy(alpha = .7f))
                inner()
            }
        }
    }
}

@Composable
fun FieldLabel(text: String) = Muted(text, Modifier.padding(top = 14.dp, bottom = 6.dp))

/** Interface icons on a 24 by 24 canvas. */
object Glyphs {
    const val PLUS = "M12 5V19M5 12H19"
    const val MINUS = "M5 12H19"
    const val BACK = "M15 5L8 12L15 19"
    const val NEXT = "M9 5L16 12L9 19"
    const val TODAY = "M12 3A9 9 0 1 0 21 12M12 7V12L16 14"
    const val PROGRESS = "M4 5V19H20M7.5 14L11 10L14 12.5L19 6.5"
    const val PLAN = "M7 21V4H18L15.5 8.5L18 13H7"
    const val SET = "M4 7H13M17 7H20M15 5V9M4 16H7M11 16H20M9 14V18"
}

@Composable
fun RoundButton(glyph: String, label: String, modifier: Modifier = Modifier, size: Dp = 50.dp, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.size(size).clip(CircleShape).background(Colors.Pill).clickable(enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Glyph(glyph, if (enabled) Colors.Ink else Color(0xFF6D655F), 20.dp) }
}

/** A name and its value. [swatch] shows which colour of the graph it belongs to. */
@Composable
fun Fact(name: String, value: String, detail: String? = null, swatch: Color? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 9.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (swatch != null) Swatch(swatch)
                Text(name)
            }
            if (detail != null) Muted(detail)
        }
        Text(value, textAlign = TextAlign.End)
    }
    Hairline()
}

@Composable
fun Swatch(color: Color) = Box(Modifier.padding(end = 8.dp).size(12.dp).clip(RoundedCornerShape(4.dp)).background(color))
