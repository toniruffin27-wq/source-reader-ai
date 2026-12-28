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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

enum class Finish { POLISHED, BURNISHED }

/** A pressable stamped control. Disabled controls keep full-strength ink on a flatter plate. */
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
            val scale = 1f - 0.04f * press
            scaleX = scale
            scaleY = scale
        }
        .drawWithCache {
            val radius = corner?.toPx() ?: (size.minDimension / 2)
            val r = CornerRadius(radius.coerceAtMost(size.minDimension / 2))
            val sheen = Brush.linearGradient(
                0f to Color.Transparent, 0.42f to Color.White.copy(alpha = if (finish == Finish.POLISHED) 0.32f else 0.18f), 0.5f to Color.Transparent, 1f to Color.Transparent,
                start = Offset(0f, size.height), end = Offset(size.width * 0.75f, 0f),
            )
            onDrawBehind {
                if (!enabled) {
                    stamp(Stamp.PRESSED, radius, depth = 0.3f)
                    drawRoundRect(Rose.Blush.copy(alpha = 0.35f), cornerRadius = r)
                    return@onDrawBehind
                }
                if (lift > 0f) drawRoundRect(Rose.Specular.copy(alpha = 0.35f * lift), Offset(-3.dp.toPx(), -3.dp.toPx()), Size(size.width + 6.dp.toPx(), size.height + 6.dp.toPx()), CornerRadius(r.x + 3.dp.toPx()))
                stamp(if (finish == Finish.POLISHED) Stamp.RAISED else Stamp.PRESSED, radius, depth = (1 - press).coerceIn(0f, 1f))
                drawRoundRect(sheen, cornerRadius = r)
                if (lift > 0f) drawRoundRect(Color.White.copy(alpha = 0.14f * lift), cornerRadius = r)
                if (press > 0f) drawRoundRect(Brush.verticalGradient(0f to Rose.Umber.copy(alpha = (0.22f * press).coerceIn(0f, 1f)), 1f to Color.Transparent), cornerRadius = r)
                if (focused) drawRoundRect(Rose.Ink, Offset(-3.dp.toPx(), -3.dp.toPx()), Size(size.width + 6.dp.toPx(), size.height + 6.dp.toPx()), CornerRadius(r.x + 3.dp.toPx()), style = Stroke(2.dp.toPx()))
            }
        }
}

private fun inkFor(enabled: Boolean) = if (enabled) Rose.Ink else Rose.Muted

/** Marks the chosen option with a dark bronze outline. */
private fun Modifier.chosen(on: Boolean, corner: Dp? = null): Modifier = if (!on) this else drawWithCache {
    val radius = corner?.toPx() ?: (size.minDimension / 2)
    val width = 2.dp.toPx()
    onDrawWithContent {
        drawContent()
        drawRoundRect(Rose.Bronze, Offset(width / 2, width / 2), Size(size.width - width, size.height - width), CornerRadius(radius - width / 2), style = Stroke(width))
    }
}

/** Soft lift under script lettering. */
val WordShadow = androidx.compose.ui.graphics.Shadow(Color(0x99FFF4EA), Offset(0f, -1.5f), 2f)

@Composable
fun GoldButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, finish: Finish = Finish.POLISHED, enabled: Boolean = true, compact: Boolean = false, large: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier.metal(finish, interaction, enabled).clickable(interaction, null, enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = if (compact) 40.dp else 50.dp).padding(horizontal = if (compact) 15.dp else 22.dp, vertical = 8.dp),
        Arrangement.spacedBy(if (compact) 7.dp else 10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(if (compact) 18.dp else 21.dp), inkFor(enabled))
        Text(text, style = if (compact) Type.Control.copy(fontSize = Type.Small.fontSize) else if (large) Type.Control.copy(fontSize = Type.Heading.fontSize * 0.9f, lineHeight = Type.Heading.lineHeight) else Type.Control, color = inkFor(enabled))
    }
}

/** A statement of fact, drawn so it cannot be mistaken for a button. */
@Composable
fun StatusLabel(text: String, modifier: Modifier = Modifier) {
    Row(modifier.heightIn(min = 40.dp).padding(horizontal = 4.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        Icon(painterResource(ai.sourcereader.app.R.drawable.ic_check), null, Modifier.size(17.dp), Rose.Ink)
        Text(text, style = Type.Small.copy(fontWeight = Type.Control.fontWeight), color = Rose.Ink)
    }
}

@Composable
fun GoldIconButton(
    @DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 46.dp, finish: Finish = Finish.BURNISHED, enabled: Boolean = true, round: Boolean = false, selected: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.size(size).metal(finish, interaction, enabled, if (round) null else size * 0.3f).chosen(selected, if (round) null else size * 0.3f).clickable(interaction, null, enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        Alignment.Center,
    ) { Icon(painterResource(icon), null, Modifier.size(size * 0.48f), inkFor(enabled)) }
}

@Composable
fun GoldChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null) {
    val interaction = remember { MutableInteractionSource() }
    val finish = if (selected) Finish.POLISHED else Finish.BURNISHED
    Row(
        modifier.metal(finish, interaction, true).chosen(selected).selectable(selected, interaction, null, role = Role.Checkbox, onClick = onClick).heightIn(min = 38.dp).padding(horizontal = 15.dp, vertical = 6.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(16.dp), inkFor(true))
        Text(text, style = Type.Small.copy(fontWeight = Type.Control.fontWeight), color = inkFor(true))
    }
}

@Composable
fun <T> GoldSegments(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(
        modifier.stamped(Stamp.RECESSED, 24.dp).padding(6.dp),
        Arrangement.spacedBy(5.dp), Arrangement.spacedBy(5.dp),
    ) {
        options.forEach { (value, label) ->
            val interaction = remember { MutableInteractionSource() }
            val active = value == selected
            Box(
                Modifier.metal(if (active) Finish.POLISHED else Finish.BURNISHED, interaction, true).chosen(active).selectable(active, interaction, null, role = Role.Tab) { onSelect(value) }
                    .heightIn(min = 38.dp).padding(horizontal = 17.dp, vertical = 8.dp),
                Alignment.Center,
            ) { Text(label, style = Type.Small.copy(fontWeight = Type.Control.fontWeight), color = inkFor(true)) }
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
            Modifier.size(62.dp, 34.dp).drawWithCache {
                val r = CornerRadius(size.height / 2)
                onDrawBehind {
                    stamp(Stamp.RECESSED, size.height / 2)
                    drawRoundRect(Metal.Fill, cornerRadius = r, alpha = travel.coerceIn(0f, 1f) * 0.85f)
                }
            },
        )
        Box(Modifier.offset { IntOffset((4.dp.toPx() + 28.dp.toPx() * travel).toInt(), 0) }.size(26.dp).metal(if (checked) Finish.POLISHED else Finish.BURNISHED, interaction, true), Alignment.Center) {
            if (checked) Icon(painterResource(ai.sourcereader.app.R.drawable.ic_check), null, Modifier.size(14.dp), Rose.Ink)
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
            ) { Box(Modifier.size(8.dp).background(Rose.Ink, CircleShape)) }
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
    drawRoundRect(Rose.Dust, cornerRadius = radius)
    drawRoundRect(Metal.Edge.copy(alpha = 0.6f), cornerRadius = radius, style = Stroke(1.dp.toPx()))
    if (fraction > 0f) drawRoundRect(Metal.Fill, size = Size(size.width * fraction.coerceIn(0f, 1f), size.height), cornerRadius = radius)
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
            Text(readout, style = Type.Small.copy(fontWeight = Type.Control.fontWeight), color = Rose.Ink)
        }
        GoldSlider(value, onChange, title, range = range, readout = readout, onFinished = onFinished)
    }
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, corner: Dp = Metal.Corner, onClick: (() -> Unit)? = null, padding: Dp = 20.dp, spacing: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.stamped(Stamp.PLATE, corner)
            .then(if (onClick != null) Modifier.clip(RoundedCornerShape(corner)).clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(padding),
        Arrangement.spacedBy(spacing), content = content,
    )
}

@Composable
fun GoldText(text: String, style: TextStyle, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Text(text, modifier, style = style.copy(brush = if (style.fontFamily == Type.Script) Metal.Hero else Metal.Lettering, shadow = if (style.fontFamily == Type.Script) WordShadow else null), maxLines = maxLines)
}

@Composable
fun ScreenTitle(text: String, summary: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    FlowRow(modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(12.dp)) {
        Column(Modifier.widthIn(max = 620.dp)) {
            GoldText(text, Type.Title, Modifier.semantics { heading() })
            Text(summary, color = LocalPalette.current.ivory)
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
        value, onChange, focus.fillMaxWidth().semantics { contentDescription = label }, textStyle = Type.Body.copy(color = LocalPalette.current.ivory), singleLine = singleLine, cursorBrush = SolidColor(Rose.Ink),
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
            cursorBrush = SolidColor(Rose.Ink), interactionSource = interaction,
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
            Modifier.fillMaxWidth().heightIn(min = minHeight).stamped(Stamp.RECESSED, 18.dp)
                .then(if (focused) Modifier.border(2.dp, Rose.Bronze, RoundedCornerShape(18.dp)) else Modifier)
                // The whole frame is the target, not just the line of text inside it.
                .pointerInput(Unit) { detectTapGestures { requester.requestFocus() } }.padding(horizontal = 17.dp, vertical = 12.dp),
            Arrangement.spacedBy(10.dp), if (singleLine) Alignment.CenterVertically else Alignment.Top,
        ) {
            Box(Modifier.weight(1f), if (singleLine) Alignment.CenterStart else Alignment.TopStart) {
                if (empty) Text(placeholder, color = LocalPalette.current.sand)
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
            modifier.padding(20.dp).imePadding().widthIn(max = 600.dp).fillMaxWidth().stamped(Stamp.PLATE, opaque = true).padding(24.dp),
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
        Box(Modifier.fillMaxSize().background(Rose.Umber.copy(alpha = 0.35f)).pointerInput(Unit) { detectTapGestures { onDismiss() } })
    }
    Box(Modifier.fillMaxSize(), if (wide) Alignment.CenterEnd else Alignment.BottomCenter) {
        val move = if (still) snap<IntOffset>() else spring(0.86f, Spring.StiffnessMediumLow, IntOffset(1, 1))
        AnimatedVisibility(
            visible,
            enter = if (wide) slideInHorizontally(move) { it } else slideInVertically(move) { it },
            exit = if (wide) slideOutHorizontally(move) { it } else slideOutVertically(move) { it },
        ) {
            Column(
                (if (wide) Modifier.fillMaxHeight().width(560.dp) else Modifier.fillMaxWidth().fillMaxHeight(0.93f))
                    .systemBarsPadding().imePadding().padding(10.dp).stamped(Stamp.PLATE, opaque = true)
                    .pointerInput(Unit) { detectTapGestures { } }.padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    GoldText(title, Type.Title.copy(fontSize = Type.Title.fontSize * 0.86f), Modifier.weight(1f).semantics { heading() })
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
