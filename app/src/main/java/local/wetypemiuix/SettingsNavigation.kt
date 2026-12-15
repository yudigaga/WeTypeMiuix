package local.wetypemiuix

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class SettingsDestination(val label: Int) {
    Home(R.string.nav_home), Theme(R.string.nav_theme), Features(R.string.nav_features), About(R.string.nav_about),
}

@Composable
internal fun SettingsNavigation(
    selected: SettingsDestination,
    onSelect: (SettingsDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = modifier.widthIn(max = 336.dp).fillMaxWidth()
            .shadow(10.dp, CircleShape, clip = false)
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(colors.surfaceContainerHigh.copy(alpha = 0.96f), colors.surface.copy(alpha = 0.90f))))
            .border(1.dp, colors.outline.copy(alpha = 0.18f), CircleShape)
            .selectableGroup().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (destination in SettingsDestination.entries) {
            val active = destination == selected
            val iconBackground by animateColorAsState(
                if (active) colors.primaryContainer else Color.Transparent,
                label = "navigation icon background",
            )
            val iconColor by animateColorAsState(
                if (active) colors.onPrimaryContainer else colors.onSurface,
                label = "navigation icon color",
            )
            Column(
                modifier = Modifier.weight(1f).heightIn(min = 50.dp).clip(RoundedCornerShape(20.dp))
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(destination) })
                    .padding(horizontal = 4.dp, vertical = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
            ) {
                Box(
                    modifier = Modifier.size(width = 38.dp, height = 28.dp).background(iconBackground, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    DestinationIcon(destination, iconColor)
                }
                Text(
                    text = stringResource(destination.label),
                    color = colors.onSurface,
                    style = MiuixTheme.textStyles.body2.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DestinationIcon(destination: SettingsDestination, tint: Color) {
    Canvas(Modifier.size(21.dp)) {
        val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            when (destination) {
                SettingsDestination.Home -> drawPath(Path().apply {
                    moveTo(3.2f, 10.3f)
                    lineTo(12f, 3.5f)
                    lineTo(20.8f, 10.3f)
                    lineTo(20.8f, 18.8f)
                    quadraticBezierTo(20.8f, 20.6f, 19f, 20.6f)
                    lineTo(14.6f, 20.6f)
                    lineTo(14.6f, 15.5f)
                    lineTo(9.4f, 15.5f)
                    lineTo(9.4f, 20.6f)
                    lineTo(5f, 20.6f)
                    quadraticBezierTo(3.2f, 20.6f, 3.2f, 18.8f)
                    close()
                }, tint, style = stroke)
                SettingsDestination.Theme -> {
                    drawPath(Path().apply {
                        moveTo(11.4f, 3.4f)
                        cubicTo(6.4f, 3.4f, 2.8f, 7.2f, 2.8f, 11.9f)
                        cubicTo(2.8f, 16.7f, 6.8f, 20.6f, 11.7f, 20.6f)
                        cubicTo(13.5f, 20.6f, 14.6f, 19.7f, 14.6f, 18.5f)
                        cubicTo(14.6f, 17.7f, 14.1f, 17.3f, 14.1f, 16.6f)
                        cubicTo(14.1f, 15.7f, 14.8f, 15f, 15.8f, 15f)
                        lineTo(18f, 15f)
                        cubicTo(20.1f, 15f, 21.2f, 13.5f, 21.2f, 11.3f)
                        cubicTo(21.2f, 6.7f, 16.8f, 3.4f, 11.4f, 3.4f)
                        close()
                    }, tint, style = stroke)
                    drawCircle(tint, radius = 1.15f, center = Offset(7.1f, 11.2f))
                    drawCircle(tint, radius = 1.15f, center = Offset(10f, 7.7f))
                    drawCircle(tint, radius = 1.15f, center = Offset(14.6f, 7.8f))
                    drawCircle(tint, radius = 1.15f, center = Offset(17.4f, 11.2f))
                }
                SettingsDestination.Features -> {
                    val tile = Size(6.7f, 6.7f)
                    val corner = CornerRadius(1.55f)
                    drawRoundRect(tint, Offset(3.5f, 3.5f), tile, corner, style = stroke)
                    drawRoundRect(tint, Offset(13.8f, 3.5f), tile, corner, style = stroke)
                    drawRoundRect(tint, Offset(3.5f, 13.8f), tile, corner, style = stroke)
                    drawRoundRect(tint, Offset(13.8f, 13.8f), tile, corner, style = stroke)
                }
                SettingsDestination.About -> {
                    drawCircle(tint, radius = 8.5f, center = Offset(12f, 12f), style = stroke)
                    drawCircle(tint, radius = 1.05f, center = Offset(12f, 8f))
                    drawLine(tint, Offset(12f, 11.3f), Offset(12f, 16.2f), strokeWidth = stroke.width, cap = stroke.cap)
                }
            }
        }
    }
}
