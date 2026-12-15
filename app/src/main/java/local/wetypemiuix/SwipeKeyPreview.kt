package local.wetypemiuix

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class SwipePreviewLayout(val rows: List<String>) {
    Qwerty(listOf(SwipeBindings.QWERTY.take(10), SwipeBindings.QWERTY.substring(10, 19), SwipeBindings.QWERTY.drop(19))),
    T9(SwipeBindings.T9.chunked(3));

    fun resolveKey(savedKey: String?): Char? = savedKey?.singleOrNull()?.takeIf { key -> rows.any { key in it } }

    fun secondaryLegend(key: Char): String? = if (this == T9) t9Legends[key.digitToInt() - 1] else null

    fun keyName(key: Char): String = secondaryLegend(key)?.let { "$key $it" } ?: key.uppercaseChar().toString()

    companion object {
        private val t9Legends = listOf("@#", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ")
    }
}

@Composable
internal fun SwipeKeyPreview(
    layout: SwipePreviewLayout,
    selectedKey: Char?,
    bindings: Map<Char, Int>,
    customLabels: Map<Int, String>,
    actionNames: Array<String>,
    onKeySelect: (Char) -> Unit,
    modifier: Modifier = Modifier,
) {
    val columns = layout.rows.maxOf(String::length)
    Column(modifier = modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (keys in layout.rows) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val sideWeight = (columns - keys.length) / 2f
                if (sideWeight > 0f) Spacer(Modifier.weight(sideWeight))
                for (key in keys) {
                    val action = bindings[key]
                    val actionName = action?.let(actionNames::getOrNull)
                    val caption = action?.let { customLabels[it] ?: SwipeBindings.defaultLabels[it] }
                    val keyName = layout.keyName(key)
                    val description = if (actionName != null) stringResource(R.string.swipe_key_bound, keyName, actionName)
                        else stringResource(R.string.swipe_key_unbound, keyName)
                    SwipeKeyCap(
                        glyph = key.uppercaseChar().toString(), legend = layout.secondaryLegend(key), caption = caption,
                        description = description, selected = key == selectedKey, onClick = { onKeySelect(key) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (sideWeight > 0f) Spacer(Modifier.weight(sideWeight))
            }
        }
    }
}

@Composable
private fun SwipeKeyCap(
    glyph: String,
    legend: String?,
    caption: String?,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    val fill = when {
        selected -> colors.primaryContainer
        caption != null -> colors.surfaceContainerHighest
        else -> colors.surface
    }
    val foreground = if (selected) colors.onPrimaryContainer else colors.onSurface
    val currentClick = rememberUpdatedState(onClick)
    Column(
        modifier = modifier.heightIn(min = if (legend == null) 52.dp else 66.dp)
            .clip(shape).background(fill).border(1.dp, if (selected) colors.primary else colors.outline.copy(alpha = 0.25f), shape)
            .pointerInput(Unit) {
                detectTapGestures { point ->
                    if (point.x >= 0f && point.y >= 0f && point.x < size.width && point.y < size.height) {
                        currentClick.value()
                    }
                }
            }
            .semantics {
                role = Role.Button
                semanticsSelected = selected
                contentDescription = description
                onClick {
                    currentClick.value()
                    true
                }
            }.padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(glyph, fontSize = 16.sp, color = foreground, modifier = Modifier.clearAndSetSemantics {})
        if (legend != null) {
            Text(legend, fontSize = 11.sp, color = foreground, modifier = Modifier.clearAndSetSemantics {})
        }
        Box(
            modifier = Modifier.fillMaxWidth().heightIn(min = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (caption != null) {
                Text(
                    caption, fontSize = if (legend != null) 11.sp else 9.sp, lineHeight = 10.sp,
                    maxLines = if (legend != null) 1 else 2, overflow = TextOverflow.Ellipsis,
                    color = if (selected) foreground else colors.onSurfaceVariantSummary,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
        }
    }
}

@Composable
internal fun BottomBarButtonPreview(layout: BottomBarLayout, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.bottom_bar_preview), style = MiuixTheme.textStyles.body2, color = colors.onSurfaceVariantSummary)
        Row(
            modifier = Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(8.dp)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (action in layout.actions) {
                Box(
                    modifier = Modifier.weight(1f).heightIn(min = 34.dp)
                        .background(colors.surfaceContainerHighest, RoundedCornerShape(6.dp)).padding(3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        action.label, color = colors.onSurface, fontSize = 12.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clearAndSetSemantics { contentDescription = action.description },
                    )
                }
            }
        }
    }
}
