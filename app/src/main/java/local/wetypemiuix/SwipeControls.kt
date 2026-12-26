package local.wetypemiuix

import android.view.ViewConfiguration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun CopySwipeScheme(
    layout: SwipePreviewLayout,
    scheme: SwipeDoublePinScheme,
    settings: KeyboardSettings,
    update: (KeyboardSettings) -> Unit,
    enabled: Boolean,
) {
    val alternatives = remember(scheme) { SwipeDoublePinScheme.entries.filterNot { it == scheme } }
    val layoutName = stringArrayResource(R.array.swipe_layouts)[layout.ordinal]
    var open by rememberSaveable(layout, scheme) { mutableStateOf(false) }
    var index by rememberSaveable(layout, scheme) { mutableIntStateOf(0) }
    var overflow by remember { mutableStateOf(false) }
    var copied by remember(layout, scheme) { mutableStateOf<KeyboardSettings?>(null) }
    ArrowPreference(
        title = stringResource(R.string.swipe_copy),
        summary = if (copied == settings) stringResource(R.string.swipe_copy_done, scheme.title, layoutName) else null,
        enabled = enabled, onClick = {
            open = true
            overflow = false
        },
    )
    val source = alternatives[index]
    OverlayDialog(title = stringResource(R.string.swipe_copy), show = open, onDismissRequest = { open = false }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OverlayDropdownPreference(
                title = stringResource(R.string.swipe_copy_from), items = alternatives.map { it.title },
                selectedIndex = index, onSelectedIndexChange = {
                    index = it
                    overflow = false
                },
            )
            Text(stringResource(R.string.swipe_copy_hint, source.title, scheme.title, layoutName),
                style = MiuixTheme.textStyles.body2)
            if (overflow) {
                Text(stringResource(R.string.swipe_over_limit), color = MiuixTheme.colorScheme.error)
                Text(stringResource(R.string.swipe_limit), style = MiuixTheme.textStyles.body2)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
                TextButton(text = stringResource(R.string.swipe_cancel), onClick = { open = false })
                TextButton(text = stringResource(R.string.swipe_copy_apply), enabled = enabled, onClick = {
                    val next = settings.copySwipeScheme(layout.isT9, source, scheme)
                    if (next == null) {
                        overflow = true
                    } else {
                        update(next)
                        copied = next
                        open = false
                    }
                }, colors = ButtonDefaults.textButtonColorsPrimary())
            }
        }
    }
}

@Composable
internal fun SwipeSymbolChoices(enabled: Boolean, choose: (String) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth()) {
        for (symbol in listOf("，", "。", "！", "？", "、", "…", "—", "@")) {
            Box(modifier = Modifier.weight(1f).clickable(enabled = enabled) { choose(symbol) }.height(44.dp),
                contentAlignment = Alignment.Center) {
                Text(symbol, color = MiuixTheme.colorScheme.primary)
            }
        }
    }
}

private data class SwipeSample(
    val state: SwipeResult,
    val offset: Offset,
    val origin: Offset,
    val stroke: SwipeStroke?,
    val distance: Int,
    val threshold: Int,
)

@Composable
internal fun SwipeTestArea(
    keyName: String,
    commands: Map<SwipeStroke, SwipeCommand>,
    settings: KeyboardSettings,
    strokes: Array<String>,
    actionNames: Array<String>,
) {
    val down = settings.int(Settings.KEY_SWIPE_DISTANCE_DP)
    val up = settings.int(Settings.KEY_SWIPE_UP_DISTANCE_DP)
    val slop = ViewConfiguration.get(LocalView.current.context).scaledTouchSlop.toFloat()
    val timeout = ViewConfiguration.getLongPressTimeout().toLong()
    val colors = MiuixTheme.colorScheme
    var sample by remember(keyName, commands, down, up) { mutableStateOf<SwipeSample?>(null) }
    var pressing by remember(keyName, commands, down, up) { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(pressing) {
        ready = false
        if (pressing && commands.keys.any { it.held }) {
            delay(timeout)
            ready = true
        }
    }
    val active = sample
    val stroke = active?.stroke
    val description = when (active?.state) {
        null -> stringResource(R.string.swipe_try_hint)
        SwipeResult.Native -> stringResource(R.string.swipe_try_stock)
        SwipeResult.Cancelled -> stringResource(R.string.swipe_try_cancelled)
        SwipeResult.Pending -> if (stroke == null) stringResource(
            if (ready) R.string.swipe_try_ready else R.string.swipe_try_pending
        ) else stringResource(R.string.swipe_try_progress, strokes[stroke.ordinal], active.distance, active.threshold)
        SwipeResult.Claimed, SwipeResult.Commit -> {
            val command = commands.getValue(requireNotNull(stroke))
            val name = if (command.text.isEmpty()) actionNames[command.action] else command.text
            val status = stringResource(if (active.state == SwipeResult.Commit) R.string.swipe_try_result else R.string.swipe_try_claimed)
            stringResource(R.string.swipe_try_action, strokes[stroke.ordinal], name, status)
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.swipe_try, keyName), style = MiuixTheme.textStyles.body1)
            Box(Modifier.fillMaxWidth().height(170.dp)
                .background(colors.surfaceContainerHighest, RoundedCornerShape(12.dp))
                .pointerInput(keyName, commands, down, up, slop, timeout) {
                    awaitEachGesture {
                        val first = awaitFirstDown(requireUnconsumed = false)
                        first.consume()
                        val tracker = SwipeTracker(commands, density, slop, down, up, timeout)
                        pressing = true
                        sample = SwipeSample(SwipeResult.Pending, Offset.Zero, first.position, null, 0, 0)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val point = event.changes.firstOrNull { it.id == first.id }
                                val delta = (point?.position ?: first.position) - first.position
                                val released = point?.pressed != true
                                val state = tracker.update(delta.x, delta.y, (point?.uptimeMillis ?: first.uptimeMillis) - first.uptimeMillis,
                                    released, singlePointer = event.changes.size == 1, cancelled = point == null || point.isConsumed)
                                event.changes.forEach { it.consume() }
                                sample = SwipeSample(state, delta, first.position, tracker.stroke, (abs(delta.y) / density).roundToInt(),
                                    (tracker.threshold / density).roundToInt())
                                if (released || state == SwipeResult.Cancelled || state == SwipeResult.Native) break
                            }
                        } finally {
                            pressing = false
                        }
                    }
                }) {
                Canvas(Modifier.fillMaxSize()) {
                    val origin = if (pressing && active != null) active.origin else center
                    for (distance in listOf(-swipeTriggerPx(up, density, slop), swipeTriggerPx(down, density, slop))) {
                        val y = origin.y + distance
                        drawLine(colors.outline.copy(alpha = 0.6f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                    }
                    val tip = if (pressing && active != null) origin + active.offset else origin
                    drawLine(colors.primary, origin, tip, 3.dp.toPx())
                    drawCircle(colors.primary, 8.dp.toPx(), tip)
                }
            }
            Text(description, style = MiuixTheme.textStyles.body2, color = colors.onSurfaceVariantSummary)
        }
    }
}
