package local.wetypemiuix

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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

internal enum class SwipePreviewLayout(val isT9: Boolean, val isDoublePin: Boolean = false) {
    Qwerty(false),
    T9(true),
    DoublePinQwerty(false, true),
    DoublePinT9(true, true);

    val rows: List<String> get() = if (isT9) t9Rows else qwertyRows

    fun gestureRows(scheme: SwipeDoublePinScheme? = null): List<List<SwipePreviewKey>> {
        val selectedScheme = if (isDoublePin) requireNotNull(scheme) else null
        fun function(key: SwipeFunctionKey, width: Float = 1f): SwipePreviewKey {
            val id = selectedScheme?.bindingId(isT9, key.id) ?: key.bindingId(isT9)
            val semicolon = key == SwipeFunctionKey.Shift && selectedScheme?.usesSemicolon == true
            return SwipePreviewKey(id, if (semicolon) ";" else key.glyph, if (semicolon) "大小写／分号" else key.label, weight = width)
        }
        val characters = rows.map { row ->
            row.map { key ->
                val glyph = key.uppercaseChar().toString()
                val legend = secondaryLegend(key)
                val id = selectedScheme?.bindingId(isT9, key.toString()) ?: key.toString()
                SwipePreviewKey(id, glyph, legend?.let { "$key $it" } ?: glyph, legend)
            }
        }
        if (isT9) {
            return listOf(
                characters[0] + function(SwipeFunctionKey.Delete, 0.85f),
                characters[1] + function(SwipeFunctionKey.NewLine, 0.85f),
                characters[2] + function(SwipeFunctionKey.Emoji, 0.85f),
                listOf(function(SwipeFunctionKey.Symbol), function(SwipeFunctionKey.Number), function(SwipeFunctionKey.Space, 1.8f),
                    function(SwipeFunctionKey.Language), function(SwipeFunctionKey.Enter)),
            )
        }
        return listOf(
            characters[0], characters[1],
            listOf(function(SwipeFunctionKey.Shift, 1.5f)) + characters[2] + function(SwipeFunctionKey.Delete, 1.5f),
            listOf(function(SwipeFunctionKey.Number, 1.3f), function(SwipeFunctionKey.Emoji), function(SwipeFunctionKey.Punctuation),
                function(SwipeFunctionKey.Space, 3.8f), function(SwipeFunctionKey.Language, 1.2f), function(SwipeFunctionKey.Enter, 1.7f)),
        )
    }

    fun resolveKey(savedKey: String?, scheme: SwipeDoublePinScheme? = null): String? =
        savedKey?.takeIf { id -> gestureRows(scheme).any { row -> row.any { it.id == id } } }

    fun secondaryLegend(key: Char): String? = when {
        !isT9 -> null
        isDoublePin && key == '1' -> "@"
        else -> t9Legends[key.digitToInt() - 1]
    }

    fun keyName(key: String, scheme: SwipeDoublePinScheme? = null): String =
        gestureRows(scheme).flatten().first { it.id == key }.name

    companion object {
        private val qwertyRows = listOf(SwipeBindings.QWERTY.take(10), SwipeBindings.QWERTY.substring(10, 19), SwipeBindings.QWERTY.drop(19))
        private val t9Rows = SwipeBindings.T9.chunked(3)
        private val t9Legends = listOf("@#", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ")
    }
}

internal data class SwipePreviewKey(val id: String, val glyph: String, val name: String, val legend: String? = null, val weight: Float = 1f)

@Composable
internal fun SwipeKeyPreview(
    layout: SwipePreviewLayout,
    stroke: SwipeStroke,
    selectedKey: String?,
    bindings: Map<String, Int>,
    customLabels: Map<Int, String>,
    actionNames: Array<String>,
    onKeySelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    scheme: SwipeDoublePinScheme? = null,
) {
    val rows = remember(layout, scheme) { layout.gestureRows(scheme) }
    val gap = Arrangement.spacedBy(4.dp)
    val keyRow: @Composable (List<SwipePreviewKey>, Float) -> Unit = { keys, inset ->
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = gap) {
                if (inset > 0f) Spacer(Modifier.weight(inset))
                for (key in keys) {
                    val action = bindings[stroke.slot(key.id)]
                    val actionName = action?.let(actionNames::getOrNull)
                    val caption = action?.let { customLabels[it] ?: SwipeBindings.defaultLabels[it] }
                    val description = if (actionName != null) stringResource(R.string.swipe_key_bound, key.name, actionName)
                        else stringResource(R.string.swipe_key_unbound, key.name)
                    SwipeKeyCap(
                        glyph = key.glyph, legend = key.legend, caption = caption,
                        description = description, selected = key.id == selectedKey, onClick = { onKeySelect(key.id) },
                        modifier = Modifier.weight(key.weight).fillMaxHeight(),
                    )
                }
                if (inset > 0f) Spacer(Modifier.weight(inset))
            }
    }
    Column(modifier = modifier.fillMaxWidth().selectableGroup(), verticalArrangement = gap) {
        if (layout.isT9) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = gap) {
                val colors = MiuixTheme.colorScheme
                Column(
                    modifier = Modifier.weight(0.85f).fillMaxHeight()
                        .background(colors.surfaceContainerHighest, RoundedCornerShape(8.dp)),
                    verticalArrangement = Arrangement.SpaceEvenly,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    for (symbol in listOf("，", "。", "？", "！")) {
                        Text(symbol, color = colors.onSurfaceVariantSummary, fontSize = 16.sp)
                    }
                }
                Column(Modifier.weight(3.85f), verticalArrangement = gap) {
                    rows.take(3).forEach { keyRow(it, 0f) }
                }
            }
            keyRow(rows.last(), 0f)
        } else {
            rows.forEachIndexed { index, keys -> keyRow(keys, if (index == 1) 0.5f else 0f) }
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
        Text(glyph, fontSize = 16.sp, color = foreground, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clearAndSetSemantics {})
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
