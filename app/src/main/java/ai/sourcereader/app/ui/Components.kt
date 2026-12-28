package ai.sourcereader.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

enum class Finish { POLISHED, BURNISHED }

/** Bevelled gold: drop shadow, metal body, moving specular sheen, bright upper rim and dark lower rim. */
@Composable
private fun Modifier.metal(finish: Finish, interaction: MutableInteractionSource, enabled: Boolean, corner: Dp? = null): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val still = LocalReduceMotion.current
    val press by animateFloatAsState(if (pressed) 1f else 0f, if (still) snap() else spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), label = "press")
    val lift by animateFloatAsState(if (hovered) 1f else 0f, if (still) snap() else tween(160), label = "hover")
    return this
        .graphicsLayer {
            val scale = 1f - 0.045f * press
            scaleX = scale
            scaleY = scale
            alpha = if (enabled) 1f else 0.42f
        }
        .drawWithCache {
            val radius = CornerRadius(corner?.toPx() ?: (size.minDimension / 2))
            val rim = 1.25.dp.toPx()
            val sheen = Brush.linearGradient(
                0f to Color.Transparent, 0.42f to Color.White.copy(alpha = if (finish == Finish.POLISHED) 0.34f else 0.16f), 0.5f to Color.Transparent, 1f to Color.Transparent,
                start = Offset(0f, size.height), end = Offset(size.width * 0.75f, 0f),
            )
            val body = if (finish == Finish.POLISHED) Metal.Polished else Metal.Burnished
            onDrawBehind {
                val depth = 3.dp.toPx() * (1 - press)
                for (i in 3 downTo 1) drawRoundRect(Color(0xFF05020A).copy(alpha = 0.17f), Offset(-i * 0.6f, depth * i / 1.6f), Size(size.width + i * 1.2f, size.height + i * 0.4f), radius)
                if (lift > 0f) drawRoundRect(Sunset.Gold.copy(alpha = 0.2f * lift), Offset(-4.dp.toPx(), -4.dp.toPx()), Size(size.width + 8.dp.toPx(), size.height + 8.dp.toPx()), CornerRadius(radius.x + 4.dp.toPx()))
                drawRoundRect(body, cornerRadius = radius)
                drawRoundRect(sheen, cornerRadius = radius)
                if (lift > 0f) drawRoundRect(Color.White.copy(alpha = 0.12f * lift), cornerRadius = radius)
                if (press > 0f) drawRoundRect(Brush.verticalGradient(0f to Sunset.Umber.copy(alpha = (0.42f * press).coerceIn(0f, 1f)), 1f to Color.Transparent), cornerRadius = radius)
                drawRoundRect(Metal.Rim, Offset(rim / 2, rim / 2), Size(size.width - rim, size.height - rim), CornerRadius(radius.x - rim / 2), style = Stroke(rim))
                if (focused) drawRoundRect(Sunset.Specular, Offset(-3.dp.toPx(), -3.dp.toPx()), Size(size.width + 6.dp.toPx(), size.height + 6.dp.toPx()), CornerRadius(radius.x + 3.dp.toPx()), style = Stroke(2.dp.toPx()))
            }
        }
}

private fun inkFor(finish: Finish) = if (finish == Finish.POLISHED) Sunset.Ink else Color(0xFFFFF1CC)

@Composable
fun GoldButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, finish: Finish = Finish.POLISHED, enabled: Boolean = true, compact: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier.metal(finish, interaction, enabled).clickable(interaction, null, enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = if (compact) 40.dp else 50.dp).padding(horizontal = if (compact) 15.dp else 22.dp, vertical = 8.dp),
        Arrangement.spacedBy(if (compact) 7.dp else 10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(if (compact) 18.dp else 21.dp), inkFor(finish))
        Text(text, style = if (compact) Type.Control.copy(fontSize = Type.Small.fontSize) else Type.Control, color = inkFor(finish), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A statement of fact, drawn so it cannot be mistaken for a button. */
@Composable
fun StatusLabel(text: String, modifier: Modifier = Modifier) {
    Row(modifier.heightIn(min = 40.dp).padding(horizontal = 4.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        Icon(painterResource(ai.sourcereader.app.R.drawable.ic_check), null, Modifier.size(17.dp), Sunset.Gold)
        Text(text, style = Type.Small.copy(fontWeight = Type.Control.fontWeight), color = Sunset.Champagne)
    }
}

@Composable
fun GoldIconButton(
    @DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 46.dp, finish: Finish = Finish.BURNISHED, enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.size(size).metal(finish, interaction, enabled).clickable(interaction, null, enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        Alignment.Center,
    ) { Icon(painterResource(icon), null, Modifier.size(size * 0.48f), inkFor(finish)) }
}

@Composable
fun GoldChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null) {
    val interaction = remember { MutableInteractionSource() }
    val finish = if (selected) Finish.POLISHED else Finish.BURNISHED
    Row(
        modifier.metal(finish, interaction, true).selectable(selected, interaction, null, role = Role.Checkbox, onClick = onClick).heightIn(min = 38.dp).padding(horizontal = 15.dp, vertical = 6.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(16.dp), inkFor(finish))
        Text(text, style = Type.Small.copy(fontWeight = Type.Control.fontWeight), color = inkFor(finish), maxLines = 1)
    }
}

@Composable
fun <T> GoldSegments(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(
        modifier.background(Color(0x59090410), RoundedCornerShape(26.dp)).border(1.dp, LocalPalette.current.hairline, RoundedCornerShape(26.dp)).padding(5.dp),
        Arrangement.spacedBy(5.dp), Arrangement.spacedBy(5.dp),
    ) {
        options.forEach { (value, label) ->
            val interaction = remember { MutableInteractionSource() }
            val active = value == selected
            Box(
                Modifier.metal(if (active) Finish.POLISHED else Finish.BURNISHED, interaction, true).selectable(active, interaction, null, role = Role.Tab) { onSelect(value) }
                    .heightIn(min = 38.dp).padding(horizontal = 17.dp, vertical = 8.dp),
                Alignment.Center,
            ) { Text(label, style = Type.Small.copy(fontWeight = Type.Control.fontWeight), color = inkFor(if (active) Finish.POLISHED else Finish.BURNISHED), maxLines = 1) }
        }
    }
}

@Composable
fun GoldSwitch(checked: Boolean, onChange: (Boolean) -> Unit, label: String, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val travel by animateFloatAsState(if (checked) 1f else 0f, if (LocalReduceMotion.current) snap() else spring(0.7f, Spring.StiffnessMedium), label = "switch")
    Box(
        modifier.toggleable(checked, interaction, null, role = Role.Switch, onValueChange = onChange).semantics { contentDescription = label }.size(62.dp, 40.dp),
        Alignment.CenterStart,
    ) {
        Box(
            Modifier.size(62.dp, 34.dp).background(Brush.horizontalGradient(listOf(Color(0xFF12071A), Color(0xFF2A1030))), CircleShape)
                .drawWithCache {
                    onDrawWithContent {
                        drawRoundRect(Metal.Burnished, cornerRadius = CornerRadius(size.height / 2), alpha = 0.25f)
                        drawRoundRect(Brush.horizontalGradient(listOf(Sunset.Antique, Sunset.Gold)), cornerRadius = CornerRadius(size.height / 2), alpha = travel.coerceIn(0f, 1f))
                        drawRoundRect(Metal.Rim, cornerRadius = CornerRadius(size.height / 2), style = Stroke(1.4.dp.toPx()))
                        drawContent()
                    }
                },
        )
        Box(Modifier.offset { IntOffset((4.dp.toPx() + 28.dp.toPx() * travel).toInt(), 0) }.size(26.dp).metal(if (checked) Finish.POLISHED else Finish.BURNISHED, interaction, true), Alignment.Center) {
            if (checked) Icon(painterResource(ai.sourcereader.app.R.drawable.ic_check), null, Modifier.size(14.dp), Sunset.Ink)
        }
    }
}

@Composable
fun GoldSlider(
    value: Float, onChange: (Float) -> Unit, label: String, modifier: Modifier = Modifier, range: ClosedFloatingPointRange<Float> = 0f..1f, readout: String = "", enabled: Boolean = true, onFinished: () -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val grow by animateFloatAsState(if (dragged || pressed) 1f else 0f, if (LocalReduceMotion.current) snap() else spring(0.6f, Spring.StiffnessMediumLow), label = "thumb")
    Slider(
        value = value.coerceIn(range), onValueChange = onChange, valueRange = range, enabled = enabled, onValueChangeFinished = onFinished, interactionSource = interaction,
        modifier = modifier.height(40.dp).semantics {
            contentDescription = label
            if (readout.isNotEmpty()) stateDescription = readout
        },
        thumb = {
            Box(
                Modifier.size(26.dp).graphicsLayer {
                    scaleX = 1f + 0.16f * grow
                    scaleY = 1f + 0.16f * grow
                }.metal(Finish.POLISHED, interaction, enabled),
                Alignment.Center,
            ) { Box(Modifier.size(8.dp).background(Sunset.Bronze, CircleShape)) }
        },
        track = { state ->
            val span = state.valueRange.endInclusive - state.valueRange.start
            val fraction = if (span == 0f) 0f else (state.value - state.valueRange.start) / span
            Box(Modifier.fillMaxWidth().height(9.dp).groove(fraction))
        },
    )
}

/** A recessed channel filled with gold up to [fraction]. */
private fun Modifier.groove(fraction: Float) = drawWithCache { grooveDrawing(fraction) }

private fun CacheDrawScope.grooveDrawing(fraction: Float) = onDrawBehind {
    val radius = CornerRadius(size.height / 2)
    drawRoundRect(Color(0xFF0B0411), cornerRadius = radius)
    drawRoundRect(Sunset.Antique.copy(alpha = 0.55f), cornerRadius = radius, style = Stroke(1.dp.toPx()))
    if (fraction > 0f) drawRoundRect(Brush.horizontalGradient(listOf(Sunset.Copper, Sunset.Gold, Sunset.Champagne), endX = (size.width * fraction).coerceAtLeast(1f)), size = Size(size.width * fraction.coerceIn(0f, 1f), size.height), cornerRadius = radius)
}

@Composable
fun GoldProgress(fraction: Float, label: String, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    Box(modifier.height(height).groove(fraction).semantics { contentDescription = "$label ${(fraction * 100).toInt()} percent" })
}

@Composable
fun LabelledSlider(
    title: String, value: Float, readout: String, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, modifier: Modifier = Modifier, onFinished: () -> Unit = {},
) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(title, style = Type.Subheading.copy(fontSize = Type.Body.fontSize))
            Text(readout, style = Type.Small, color = Sunset.Champagne)
        }
        GoldSlider(value, onChange, title, range = range, readout = readout, onFinished = onFinished)
    }
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, corner: Dp = 24.dp, onClick: (() -> Unit)? = null, padding: Dp = 20.dp, spacing: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(corner)
    Column(
        modifier.clip(shape).background(Brush.verticalGradient(listOf(palette.glassTop, palette.glassBottom)), shape)
            .border(1.dp, Brush.linearGradient(listOf(Sunset.Champagne.copy(alpha = if (palette.highContrast) 1f else 0.62f), palette.hairline, Sunset.Bronze.copy(alpha = 0.35f), palette.hairline)), shape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(padding),
        Arrangement.spacedBy(spacing), content = content,
    )
}

@Composable
fun GoldText(text: String, style: TextStyle, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Text(text, modifier, style = style.copy(brush = Metal.Lettering), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
fun ScreenTitle(text: String, summary: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    FlowRow(modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(12.dp)) {
        Column(Modifier.widthIn(max = 620.dp)) {
            GoldText(text, Type.Title, Modifier.semantics { heading() })
            Text(summary, color = LocalPalette.current.sand)
        }
        Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically, actions)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, detail: String? = null) {
    Column(modifier) {
        GoldText(text, Type.Heading, Modifier.semantics { heading() })
        if (detail != null) Text(detail, style = Type.Small, color = LocalPalette.current.sand)
    }
}

@Composable
fun SettingRow(title: String, detail: String, modifier: Modifier = Modifier, control: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 6.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.Subheading)
            Text(detail, style = Type.Small, color = LocalPalette.current.sand)
        }
        control()
    }
}

@Composable
fun ToggleRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) = SettingRow(title, detail) { GoldSwitch(checked, onChange, title) }

@Composable
fun GoldField(
    value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, placeholder: String = "", singleLine: Boolean = true, minHeight: Dp = 52.dp, secret: Boolean = false,
    keyboard: KeyboardOptions = KeyboardOptions.Default, onDone: (() -> Unit)? = null, trailing: @Composable (() -> Unit)? = null,
) = FieldFrame(label, modifier, minHeight, value.isEmpty(), placeholder, singleLine, trailing) { interaction, focus ->
    BasicTextField(
        value, onChange, focus.fillMaxWidth().semantics { contentDescription = label }, textStyle = Type.Body.copy(color = LocalPalette.current.ivory), singleLine = singleLine, cursorBrush = SolidColor(Sunset.Champagne),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None, keyboardOptions = keyboard, keyboardActions = KeyboardActions { onDone?.invoke() }, interactionSource = interaction,
    )
}

/** Field that exposes its selection, used by the composer so markup can wrap chosen words. */
@Composable
fun GoldEditor(value: TextFieldValue, onChange: (TextFieldValue) -> Unit, label: String, placeholder: String, modifier: Modifier = Modifier, minHeight: Dp = 150.dp, maxHeight: Dp = 320.dp) =
    FieldFrame(label, modifier, minHeight, value.text.isEmpty(), placeholder, false, null) { interaction, focus ->
        BasicTextField(
            value, onChange, focus.fillMaxWidth().heightIn(max = maxHeight).semantics { contentDescription = label },
            textStyle = Type.Body.copy(color = LocalPalette.current.ivory, fontFamily = Type.Literata, fontSize = Type.Heading.fontSize * 0.86f, lineHeight = Type.Heading.lineHeight * 1.05f),
            cursorBrush = SolidColor(Sunset.Champagne), interactionSource = interaction,
        )
    }

@Composable
private fun FieldFrame(
    label: String, modifier: Modifier, minHeight: Dp, empty: Boolean, placeholder: String, singleLine: Boolean, trailing: @Composable (() -> Unit)?, input: @Composable (MutableInteractionSource, Modifier) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val requester = remember { FocusRequester() }
    Column(modifier) {
        Text(label, Modifier.padding(start = 6.dp, bottom = 6.dp), style = Type.Small, color = LocalPalette.current.sand)
        Row(
            Modifier.fillMaxWidth().heightIn(min = minHeight).background(Color(0x9E0A0511), RoundedCornerShape(20.dp))
                .border(if (focused) 2.dp else 1.dp, if (focused) Metal.Rim else SolidColor(LocalPalette.current.hairline), RoundedCornerShape(20.dp))
                // The whole frame is the target, not just the line of text inside it.
                .pointerInput(Unit) { detectTapGestures { requester.requestFocus() } }.padding(horizontal = 17.dp, vertical = 12.dp),
            Arrangement.spacedBy(10.dp), if (singleLine) Alignment.CenterVertically else Alignment.Top,
        ) {
            Box(Modifier.weight(1f), if (singleLine) Alignment.CenterStart else Alignment.TopStart) {
                if (empty) Text(placeholder, color = LocalPalette.current.sand.copy(alpha = 0.82f), maxLines = if (singleLine) 1 else 4, overflow = TextOverflow.Ellipsis)
                input(interaction, Modifier.focusRequester(requester))
            }
            trailing?.invoke()
        }
    }
}

@Composable
fun GoldDialog(title: String, onDismiss: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier.padding(20.dp).imePadding().widthIn(max = 600.dp).fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFF35163C), Color(0xFF170A20))), RoundedCornerShape(28.dp))
                .border(1.dp, Metal.Rim, RoundedCornerShape(28.dp)).padding(24.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            GoldText(title, Type.Heading.copy(fontSize = Type.Heading.fontSize * 1.15f), Modifier.semantics { heading() })
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp), content = content)
            FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp, Alignment.End), Arrangement.spacedBy(10.dp)) { this@FlowRow.actions() }
        }
    }
}

/** Slides from the right on tablets and rises from the bottom on phones. */
@Composable
fun SideSheet(visible: Boolean, onDismiss: () -> Unit, title: String, wide: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val still = LocalReduceMotion.current
    AnimatedVisibility(visible, enter = fadeIn(if (still) snap() else tween(180)), exit = fadeOut(if (still) snap() else tween(180))) {
        Box(Modifier.fillMaxSize().background(Color(0xB3060309)).pointerInput(Unit) { detectTapGestures { onDismiss() } })
    }
    Box(Modifier.fillMaxSize(), if (wide) Alignment.CenterEnd else Alignment.BottomCenter) {
        val move = if (still) snap<IntOffset>() else spring(0.86f, Spring.StiffnessMediumLow, IntOffset(1, 1))
        AnimatedVisibility(
            visible,
            enter = if (wide) slideInHorizontally(move) { it } else slideInVertically(move) { it },
            exit = if (wide) slideOutHorizontally(move) { it } else slideOutVertically(move) { it },
        ) {
            val shape = if (wide) RoundedCornerShape(topStart = 30.dp, bottomStart = 30.dp) else RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
            Column(
                (if (wide) Modifier.fillMaxHeight().width(560.dp) else Modifier.fillMaxWidth().fillMaxHeight(0.93f))
                    .background(Brush.verticalGradient(listOf(Color(0xFF241030), Color(0xFF150A1F), Color(0xFF33121F))), shape).border(1.dp, Metal.Rim, shape)
                    .pointerInput(Unit) { detectTapGestures { } }.systemBarsPadding().imePadding().padding(start = 24.dp, end = 24.dp, top = 20.dp),
            ) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    GoldText(title, Type.Title.copy(fontSize = Type.Title.fontSize * 0.86f), Modifier.semantics { heading() })
                    GoldIconButton(ai.sourcereader.app.R.drawable.ic_close, "Close $title", onDismiss)
                }
                Spacer(Modifier.height(12.dp))
                content()
            }
        }
    }
}

@Composable
fun EmptyNote(title: String, detail: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    GlassCard(modifier.fillMaxWidth()) {
        Text(title, style = Type.Heading)
        Text(detail, Modifier.padding(top = 4.dp, bottom = 10.dp), color = LocalPalette.current.sand)
        action()
    }
}
