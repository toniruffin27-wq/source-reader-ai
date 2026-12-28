package ai.sourcereader.app.ui

import ai.sourcereader.app.audio.WordSpan
import ai.sourcereader.app.model.Annotation
import ai.sourcereader.app.model.AnnotationKind
import ai.sourcereader.app.model.Block
import ai.sourcereader.app.model.BlockKind
import ai.sourcereader.app.model.HighlightTint
import ai.sourcereader.app.model.ProsodyMark
import ai.sourcereader.app.model.ReaderSettings
import ai.sourcereader.app.model.Sentence
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

fun tintColor(tint: HighlightTint): Color = when (tint) {
    HighlightTint.GOLD -> Color(0xFFE0B357)
    HighlightTint.ROSE -> Color(0xFFD9608A)
    HighlightTint.EMBER -> Color(0xFFE2703A)
    HighlightTint.VIOLET -> Color(0xFF8F6FE0)
}

/** One paragraph of the page. Narration position is read only while drawing, so following along never recomposes text. */
@Composable
fun ReadingText(
    block: Block, text: String, settings: ReaderSettings, annotations: List<Annotation>, marks: List<ProsodyMark>, sentence: State<Sentence?>, word: State<WordSpan?>, selection: State<TextRange?>,
    onTap: (Int) -> Unit, onSelect: (TextRange) -> Unit, onLayout: (TextLayoutResult) -> Unit, modifier: Modifier = Modifier,
) {
    var layout by remember(block.id) { mutableStateOf<TextLayoutResult?>(null) }
    val haptics = LocalHapticFeedback.current
    val palette = LocalPalette.current
    val still = LocalReduceMotion.current
    val glow = remember(block.id) { Animatable(Rect.Zero, Rect.VectorConverter) }

    LaunchedEffect(block.id, still) {
        snapshotFlow { word.value?.takeIf { it.start >= block.start && it.end <= block.end } to layout }.collect { (current, result) ->
            if (current == null || result == null) {
                glow.snapTo(Rect.Zero)
                return@collect
            }
            val target = lineRects(result, current.start - block.start, current.end - block.start).firstOrNull() ?: return@collect
            // Glide along a line, but never streak across the page to the next one.
            if (still || glow.value == Rect.Zero || kotlin.math.abs(glow.value.top - target.top) > 2f || target.left < glow.value.left) glow.snapTo(target)
            else glow.animateTo(target, tween(((current.endMs - current.startMs) / 4).toInt().coerceIn(30, 90)))
        }
    }

    Text(
        text = remember(block.id, text) { text.substring(block.start, block.end) },
        style = styleFor(block, settings, palette),
        onTextLayout = {
            layout = it
            onLayout(it)
        },
        modifier = modifier.fillMaxWidth().padding(paddingFor(block)).drawBehind {
            val result = layout ?: return@drawBehind
            val length = block.end - block.start
            fun local(offset: Int) = (offset - block.start).coerceIn(0, length)
            for (annotation in annotations) {
                val rects = lineRects(result, local(annotation.start), local(annotation.end))
                when (annotation.kind) {
                    AnnotationKind.HIGHLIGHT -> rects.forEach { wash(it, tintColor(annotation.tint).copy(alpha = 0.36f)) }
                    AnnotationKind.NOTE -> rects.forEach { drawRect(Color(0xFFF2B8D0), Offset(it.left, it.bottom - 3.dp.toPx()), Size(it.width, 2.dp.toPx())) }
                    AnnotationKind.CLIP -> rects.forEach { drawRect(Sunset.Ember, Offset(it.left, it.bottom - 3.dp.toPx()), Size(it.width, 1.5.dp.toPx())) }
                    AnnotationKind.BOOKMARK -> rects.firstOrNull()?.let { drawRoundRect(Metal.Polished, Offset(-16.dp.toPx(), it.top + it.height * 0.2f), Size(5.dp.toPx(), it.height * 0.62f), CornerRadius(3.dp.toPx())) }
                }
            }
            for (mark in marks) lineRects(result, local(mark.start), local(maxOf(mark.end, mark.start + 1))).forEach { rect ->
                var x = rect.left
                while (x < rect.right) {
                    drawCircle(Sunset.Gold.copy(alpha = 0.8f), 1.1.dp.toPx(), Offset(x, rect.bottom - 1.5.dp.toPx()))
                    x += 5.dp.toPx()
                }
            }
            val spoken = sentence.value
            if (settings.highlightSentences && spoken != null && spoken.start >= block.start && spoken.end <= block.end) {
                lineRects(result, local(spoken.start), local(spoken.end)).forEach { wash(it, Sunset.Gold.copy(alpha = if (palette.highContrast) 0.3f else 0.15f), 3f) }
            }
            if (settings.highlightWords && glow.value != Rect.Zero) {
                val rect = glow.value.inflate(3.dp.toPx())
                drawRoundRect(
                    Brush.radialGradient(listOf(Sunset.Gold.copy(alpha = 0.42f), Color.Transparent), rect.center, rect.width.coerceAtLeast(rect.height) * 0.85f),
                    Offset(rect.left - 12.dp.toPx(), rect.top - 6.dp.toPx()), Size(rect.width + 24.dp.toPx(), rect.height + 12.dp.toPx()), CornerRadius(18.dp.toPx()),
                )
                drawRoundRect(Brush.verticalGradient(listOf(Sunset.Champagne.copy(alpha = 0.42f), Sunset.Antique.copy(alpha = 0.62f)), rect.top, rect.bottom), rect.topLeft, rect.size, CornerRadius(7.dp.toPx()))
            }
            selection.value?.let { range ->
                if (range.min < block.end && range.max > block.start) lineRects(result, local(range.min), local(range.max)).forEach { wash(it, Color(0xFF9C7BFF).copy(alpha = 0.45f), 2f) }
            }
        }.pointerInput(block.id) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val held = awaitLongPressOrCancellation(down.id)
                val result = layout ?: return@awaitEachGesture
                fun wordAt(position: Offset): TextRange {
                    val range = result.getWordBoundary(result.getOffsetForPosition(position).coerceIn(0, (block.end - block.start - 1).coerceAtLeast(0)))
                    return TextRange(block.start + range.min, block.start + range.max)
                }
                if (held == null) {
                    val change = currentEvent.changes.firstOrNull { it.id == down.id }
                    if (change != null && !change.pressed && !change.isConsumed) onTap(block.start + result.getOffsetForPosition(down.position))
                } else {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    val anchor = wordAt(held.position)
                    onSelect(anchor)
                    drag(held.id) { change ->
                        val here = wordAt(change.position)
                        onSelect(TextRange(minOf(anchor.min, here.min), maxOf(anchor.max, here.max)))
                        change.consume()
                    }
                }
            }
        }.semantics {
            if (block.kind == BlockKind.HEADING || block.kind == BlockKind.TITLE) heading()
            customActions = listOf(
                CustomAccessibilityAction("Listen from here") {
                    onTap(block.start)
                    true
                },
                CustomAccessibilityAction("Select this paragraph") {
                    onSelect(TextRange(block.start, block.end))
                    true
                },
            )
        },
    )
}

private fun DrawScope.wash(rect: Rect, color: Color, spread: Float = 2f) {
    val inset = spread.dp.toPx()
    drawRoundRect(color, Offset(rect.left - inset, rect.top + 1), Size(rect.width + inset * 2, rect.height - 2), CornerRadius(6.dp.toPx()))
}

/** One rectangle per visual line of a range, hugging the glyphs rather than the full line height. */
internal fun lineRects(layout: TextLayoutResult, start: Int, end: Int): List<Rect> {
    if (end <= start || layout.layoutInput.text.isEmpty()) return emptyList()
    val last = (end - 1).coerceAtMost(layout.layoutInput.text.length - 1)
    val lines = layout.getLineForOffset(start)..layout.getLineForOffset(last)
    val fontPx = with(layout.layoutInput.density) { layout.layoutInput.style.fontSize.toPx() }
    return lines.map { line ->
        val from = maxOf(start, layout.getLineStart(line))
        val to = minOf(last, layout.getLineEnd(line, visibleEnd = true) - 1).coerceAtLeast(from)
        val left = layout.getBoundingBox(from)
        val right = layout.getBoundingBox(to)
        val baseline = layout.getLineBaseline(line)
        Rect(minOf(left.left, right.left), baseline - fontPx * 0.98f, maxOf(left.right, right.right), baseline + fontPx * 0.36f)
    }
}

private fun paddingFor(block: Block): PaddingValues = when (block.kind) {
    BlockKind.TITLE -> PaddingValues(top = 6.dp, bottom = 14.dp)
    BlockKind.HEADING -> PaddingValues(top = if (block.level <= 2) 26.dp else 16.dp, bottom = 6.dp)
    BlockKind.LIST_ITEM -> PaddingValues(start = 22.dp, top = 3.dp, bottom = 3.dp)
    BlockKind.QUOTE -> PaddingValues(start = 28.dp, end = 20.dp, top = 8.dp, bottom = 8.dp)
    BlockKind.FOOTNOTE -> PaddingValues(start = 22.dp, top = 6.dp, bottom = 6.dp)
    else -> PaddingValues(vertical = 8.dp)
}

private fun styleFor(block: Block, settings: ReaderSettings, palette: Palette): TextStyle {
    val base = Type.reading(settings.font).copy(
        fontSize = settings.fontSize.sp, lineHeight = settings.lineHeight.em, color = palette.ivory, lineBreak = LineBreak.Paragraph, hyphens = Hyphens.None,
    )
    return when (block.kind) {
        BlockKind.TITLE -> base.copy(fontSize = (settings.fontSize * 1.75f).sp, lineHeight = 1.22.em, fontWeight = FontWeight.SemiBold, brush = Metal.Lettering)
        BlockKind.HEADING -> base.copy(fontSize = (settings.fontSize * (if (block.level <= 2) 1.34f else 1.14f)).sp, lineHeight = 1.3.em, fontWeight = FontWeight.SemiBold, color = Sunset.Champagne)
        BlockKind.QUOTE -> base.copy(fontStyle = FontStyle.Italic)
        BlockKind.FOOTNOTE -> base.copy(fontSize = (settings.fontSize * 0.8f).sp, color = palette.sand)
        BlockKind.CODE -> base.copy(fontFamily = FontFamily.Monospace, fontSize = (settings.fontSize * 0.78f).sp, lineHeight = 1.45.em)
        else -> base
    }
}
