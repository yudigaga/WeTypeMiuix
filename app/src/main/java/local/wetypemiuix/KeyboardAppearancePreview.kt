package local.wetypemiuix

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun KeyboardAppearancePreview(settings: KeyboardSettings, modifier: Modifier = Modifier) {
    var layoutIndex by rememberSaveable { mutableIntStateOf(SwipePreviewLayout.Qwerty.ordinal) }
    val layouts = stringArrayResource(R.array.swipe_layouts)
    val layout = SwipePreviewLayout.entries[layoutIndex]
    val colors = MiuixTheme.colorScheme
    val night = isSystemInDarkTheme()
    val customColor = settings.int(Settings.KEY_CUSTOM_THEME_COLOR)
    val keyTheme = settings.int(Settings.KEY_KEY_THEME)
    val candidateTheme = settings.int(Settings.KEY_CANDIDATE_THEME)
    val monet = if (keyTheme == Settings.THEME_MONET) keyboardMonetPalette(LocalContext.current, night) else null
    val keyPalette = monet?.keys ?: if (keyTheme == 0) null else keyboardPalette(keyTheme, night, customColor)
    val candidatePalette = monet?.keys ?: if (candidateTheme == 0) null else keyboardPalette(candidateTheme, night, customColor)
    val keyFill = keyPalette?.let { Color(it.surface) } ?: colors.surface
    val keyText = keyPalette?.let { Color(it.label) } ?: colors.onSurface
    val keyOutline = keyPalette?.let { Color(it.border) } ?: colors.outline.copy(alpha = 0.24f)
    val candidateFill = candidatePalette?.let { Color(it.candidate) } ?: colors.surfaceContainerHighest
    val candidateLabel = monet?.let { Color(it.candidateLabel) } ?: colors.onSurface
    val surfaceLabel = monet?.let { Color(it.keys.label) } ?: colors.onSurface
    val keyboardSurface = monet?.let { Color(it.backdrop) }
        ?: if (keyPalette != null) Color(keyboardBackdrop(night)) else colors.surfaceContainerHigh
    val functionKeyFill = monet?.let { Color(it.functionKeySurface) } ?: keyFill
    val pressedFill = monet?.let { Color(it.keys.pressOverlay).compositeOver(keyFill) }
    val keyShape = previewCorner(settings.int(Settings.KEY_KEY_CORNER), stock = 6, max = 17)
    val candidateShape = previewCorner(settings.int(Settings.KEY_CANDIDATE_CORNER), stock = 6, max = 14)
    val candidateText = 14.sp * (settings.int(Settings.KEY_CANDIDATE_TEXT_SCALE) / 100f)
    val mainText = 15.sp * (settings.int(Settings.KEY_MAIN_TEXT_SCALE) / 100f)
    val hintText = 8.sp * (settings.int(Settings.KEY_SUB_TEXT_SCALE) / 100f)
    val hintOffsetX = settings.int(Settings.KEY_SECONDARY_LABEL_X).dp * 0.5f
    val hintOffsetY = settings.int(Settings.KEY_SECONDARY_LABEL_Y).dp * 0.5f
    val opacity = settings.int(Settings.KEY_OPACITY) / 100f
    val sample = stringResource(R.string.theme_preview_sample, layouts[layoutIndex])
    val layoutShape = RoundedCornerShape(10.dp)

    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(R.string.theme_preview), style = MiuixTheme.textStyles.title4,
                modifier = Modifier.semantics { heading() },
            )
            Row(
                modifier = Modifier.fillMaxWidth().selectableGroup().clip(layoutShape)
                    .background(colors.surfaceContainerHigh).padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                layouts.forEachIndexed { index, label ->
                    val selected = index == layoutIndex
                    Box(
                        modifier = Modifier.weight(1f).heightIn(min = 42.dp).clip(RoundedCornerShape(8.dp))
                            .background(if (selected) colors.primaryContainer else Color.Transparent)
                            .selectable(selected = selected, role = Role.Tab, onClick = { layoutIndex = index })
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, style = MiuixTheme.textStyles.body2,
                            color = if (selected) colors.onPrimaryContainer else colors.onSurface)
                    }
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = sample }
                    .graphicsLayer { alpha = opacity }.clip(RoundedCornerShape(14.dp))
                    .background(keyboardSurface).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = "ni hao", color = if (monet != null) surfaceLabel else colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.body2,
                    modifier = Modifier.padding(start = (6 + settings.int(Settings.KEY_PINYIN_START_OFFSET)).dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    for ((index, item) in listOf("你好", "您好", "你好呀").withIndex()) {
                        Box(
                            modifier = Modifier.weight(1f).heightIn(min = 30.dp)
                                .background(if (index == 0) candidateFill else Color.Transparent, candidateShape)
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = item, color = candidateLabel, fontSize = candidateText,
                                lineHeight = candidateText * 1.25f,
                                fontWeight = if (index == 0) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                val t9 = layout == SwipePreviewLayout.T9
                for ((row, keys) in previewRows(layout).withIndex()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!t9 && row != 0) Spacer(Modifier.weight(0.5f))
                        for (key in keys) {
                            Column(
                                modifier = Modifier.weight(if (t9 && key.function) 0.64f else 1f)
                                    .heightIn(min = if (t9) 42.dp else if (row == 0) 36.dp else 31.dp)
                                    .clip(keyShape)
                                    .background(when {
                                        key.function -> functionKeyFill
                                        key.pressed && pressedFill != null -> pressedFill
                                        else -> keyFill
                                    })
                                    .border(1.dp, keyOutline, keyShape)
                                    .padding(horizontal = 1.dp, vertical = 3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                if (key.hint != null) {
                                    Text(
                                        text = key.hint, color = keyText.copy(alpha = 0.82f),
                                        fontSize = hintText, lineHeight = hintText * 1.05f, maxLines = 1,
                                        modifier = Modifier.align(Alignment.End).padding(end = 3.dp).offset(hintOffsetX, hintOffsetY),
                                    )
                                }
                                Text(
                                    text = key.label, color = keyText, fontSize = mainText,
                                    lineHeight = mainText * 1.15f, maxLines = 1, overflow = TextOverflow.Clip,
                                )
                            }
                        }
                        if (!t9 && row != 0) Spacer(Modifier.weight(0.5f))
                    }
                }
            }
        }
    }
}

private data class PreviewKey(val label: String, val hint: String? = null, val function: Boolean = false, val pressed: Boolean = false)

private fun previewRows(layout: SwipePreviewLayout): List<List<PreviewKey>> = when (layout) {
    SwipePreviewLayout.Qwerty -> listOf("QWERTYUIOP", "ASDFGHJKL", "⇧ZXCVBNM⌫").mapIndexed { row, keys ->
        keys.mapIndexed { column, key ->
            PreviewKey(key.toString(), if (row == 0) ((column + 1) % 10).toString() else null,
                function = key == '⇧' || key == '⌫', pressed = key == 'D')
        }
    }
    SwipePreviewLayout.T9 -> layout.rows.mapIndexed { row, numbers ->
        listOf(PreviewKey(listOf("，", "。", "？")[row], function = true)) + numbers.map { number ->
            PreviewKey(requireNotNull(layout.secondaryLegend(number)), number.toString(), pressed = number == '5')
        } + PreviewKey(listOf("⌫", "换行", "发送")[row], function = true)
    }
}

private fun previewCorner(value: Int, stock: Int, max: Int): RoundedCornerShape =
    RoundedCornerShape(if (value < 0) stock.dp else (value / 3f).coerceAtMost(max.toFloat()).dp)
