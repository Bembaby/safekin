package dev.safekin.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.safekin.designsystem.LocalPalette
import dev.safekin.domain.Day
import dev.safekin.domain.Metric
import java.time.format.TextStyle
import java.util.Locale

/** Compact cell text. History carries the full wording for every day. */
private fun Long.written(metric: Metric) = if (metric == Metric.SLEEP) {
    String.format(Locale.US, "%d:%02d", this / 3600, this % 3600 / 60)
} else {
    String.format(Locale.US, "%,d", this)
}

/**
 * Written-in weeks, with the last one marked. A day without a total stays blank, so it can never
 * be read as a zero. When large text leaves no room for figures, the date and bar remain.
 */
@Composable
fun WeekSheet(days: List<Day>, metric: Metric) {
    val palette = LocalPalette.current
    val density = LocalDensity.current
    val top = days.maxOf { it.total ?: 0 }.coerceAtLeast(1)
    val found = days.count { it.total != null }
    val summary =
        "${metric.title} by day, ${days.first().date.pretty()} to ${days.last().date.pretty()}. " +
            "$found of ${days.size} days have a total. Daily values are in History."
    BoxWithConstraints(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = summary }
    ) {
        val figures = maxWidth / 7 >= 44.dp * density.fontScale
        val cell = with(density) { if (figures) 37.sp.toDp() + 13.dp else 20.sp.toDp() + 15.dp }
        Column {
            Row {
                days.take(7).forEach {
                    val length = if (figures) TextStyle.SHORT else TextStyle.NARROW
                    Text(
                        it.date.dayOfWeek.getDisplayName(length, Locale.US),
                        Modifier.weight(1f).padding(start = 4.dp, bottom = 3.dp),
                        color = palette.soft,
                        fontSize = 13.sp,
                        maxLines = 1
                    )
                }
            }
            Column(Modifier.border(1.dp, palette.edge)) {
                val weeks = days.chunked(7)
                weeks.forEachIndexed { index, week ->
                    val recent = index == weeks.lastIndex
                    if (index > 0) HorizontalDivider(color = palette.rule)
                    Row(
                        Modifier.height(cell)
                            .background(if (recent) palette.band else Color.Transparent)
                    ) {
                        week.forEachIndexed { place, day ->
                            if (place > 0) VerticalDivider(color = palette.rule)
                            val opens = day == days.first() || day.date.dayOfMonth == 1
                            Cell(
                                date =
                                    if (opens && figures) {
                                        day.date.format(shortDate)
                                    } else {
                                        day.date.dayOfMonth.toString()
                                    },
                                figure =
                                    day.total?.takeIf { figures || it == 0L }?.written(metric),
                                share = (day.total ?: 0) / top.toFloat(),
                                ink = if (recent) palette.pen else palette.before,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Cell(date: String, figure: String?, share: Float, ink: Color, modifier: Modifier) {
    val palette = LocalPalette.current
    Box(modifier.fillMaxHeight()) {
        Column(Modifier.padding(start = 4.dp, top = 2.dp)) {
            Text(date, color = palette.soft, fontSize = 12.sp, lineHeight = 17.sp, maxLines = 1)
            if (figure != null) {
                Text(
                    figure,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        if (share > 0) {
            Spacer(
                Modifier.align(Alignment.BottomStart)
                    .fillMaxWidth(share)
                    .height(6.dp)
                    .background(ink)
            )
        }
    }
}
