@file:OptIn(ExperimentalMaterial3Api::class)

package dev.jackfruit.training

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jackfruit.training.res.*
import dev.jackfruit.training.res.Res
import kotlinx.datetime.LocalDate
import kotlin.math.min

@Composable
fun ProgressScreen(state: AppState, navigation: @Composable () -> Unit) {
    val view = state.progress
    var open by remember { mutableStateOf<Activity?>(null) }
    val today = state.today
    val scheduled = state.scheduled()
    val activities = state.activities.toList()
    Scaffold(topBar = { TopAppBar({ Text("Progress") }) }, bottomBar = navigation) { padding ->
        if (scheduled.isEmpty() && activities.isEmpty()) {
            EmptyState(
                Res.drawable.bar_chart, "Nothing to show yet", "Your past activities and planned sessions will appear here.",
                "Choose a plan", Modifier.padding(padding),
            ) { state.open(Screen.ChoosePlan) }
            return@Scaffold
        }
        val sports = Sport.entries.filter { s -> activities.any { sportOf(it) == s } || scheduled.any { it.workout.sport == s } }
        val sport = view.sport?.takeIf { it in sports }
        val buckets = remember(activities, scheduled, today, view.span, view.metric, sport) {
            buckets(activities, scheduled, today, view.span, view.metric, sport)
        }
        val index = buckets.indexOfFirst { view.selected in it.start..it.end }.takeIf { it >= 0 }
            ?: buckets.indexOfFirst { today in it.start..it.end }
        val selected = buckets[index]
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Segments(Span.entries, view.span, { it.label }, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { view.show(it) }
                ChipRow(Metric.entries, view.metric, { it.label }) { view.metric = it }
                if (sports.size > 1) ChipRow(listOf(null) + sports, sport, { it?.label ?: "All sports" }) { view.sport = it }
                Readout(selected, view, today)
                Chart(buckets, index, view, today)
                Text(
                    "Pinch to zoom. Tap a bar for details.", Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider()
            }
            items(selected.done, key = { it.id }) { a -> ActivityRow(a) { open = a } }
            items(selected.planned, key = { "${it.plan.id}/${it.workout.id}" }) { s ->
                ListItem(
                    headlineContent = { Text(s.workout.name) },
                    supportingContent = { Text("Planned · ${summary(s.workout)}") },
                    leadingContent = { AppIcon(icon(s.workout.sport), s.workout.sport.label) },
                    trailingContent = { Text("${s.date.dayName()} ${s.date.day}") },
                    modifier = Modifier.clickable { state.open(Screen.Detail(s)) },
                )
            }
        }
    }
    open?.let { ModalBottomSheet({ open = null }) { ActivityDetails(it) } }
}

@Composable
private fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        options.forEach { FilterChip(it == selected, { onSelect(it) }, { Text(label(it)) }) }
    }
}

private val doneColor @Composable get() = MaterialTheme.colorScheme.primary
private val plannedColor @Composable get() = MaterialTheme.colorScheme.primary.copy(alpha = 0.38f).compositeOver(MaterialTheme.colorScheme.surface)

/** The selected bar in words, which is also the key to the two colours. */
@Composable
private fun Readout(b: Bucket, view: ProgressView, today: LocalDate) {
    val metric = view.metric
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title(b, view.span, today), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(metric.format(b.total), style = MaterialTheme.typography.headlineMedium)
        Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(20.dp)) {
            Key(doneColor, "Done ${metric.format(b.doneValue)}")
            if (metric.planned) Key(plannedColor, "Planned ${metric.format(b.plannedValue)}")
            else Text("Finished activities only", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Key(color: Color, text: String) {
    Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(color, RoundedCornerShape(3.dp)))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

private val ABOVE = 10.dp
private val PLOT = 200.dp
private val LABELS = 44.dp
private val AXIS = 44.dp

@Composable
private fun Chart(buckets: List<Bucket>, index: Int, view: ProgressView, today: LocalDate) {
    val metric = view.metric
    val ticks = ticks(buckets.maxOf { it.total }, whole = metric == Metric.Sessions)
    val top = ticks.last()
    val grid = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val labels = MaterialTheme.typography.labelSmall
    Column(Modifier.padding(start = 8.dp, end = 16.dp)) {
        Text(metric.unit, Modifier.padding(start = 8.dp), style = labels, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.height(ABOVE + PLOT + LABELS)) {
            Box(Modifier.width(AXIS).fillMaxHeight()) {
                ticks.forEach { tick ->
                    Text(
                        formatTick(tick),
                        Modifier.fillMaxWidth().offset(y = ABOVE + PLOT * (1 - tick / top).toFloat() - 8.dp).padding(end = 8.dp),
                        style = labels, textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            BoxWithConstraints(
                Modifier.weight(1f).fillMaxHeight()
                    .drawBehind {
                        ticks.forEach { tick ->
                            val y = (ABOVE + PLOT * (1 - tick / top).toFloat()).toPx()
                            drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                        }
                    }
                    .pinch(view),
            ) {
                val list = rememberLazyListState()
                val slot = view.width.dp
                val shift = with(LocalDensity.current) { ((maxWidth - slot) / 2).roundToPx() }
                // Puts the selected bar in the middle when the screen opens or the span changes.
                LaunchedEffect(view.span, buckets.first().start) { list.scrollToItem(index, -shift) }
                LazyRow(state = list, modifier = Modifier.fillMaxSize()) {
                    items(buckets.size, key = { buckets[it].start.toString() }) { i ->
                        val b = buckets[i]
                        Bar(b, i == index, today in b.start..b.end, top, slot, view, today) {
                            view.selected = if (today in b.start..b.end) today else b.start
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Bar(b: Bucket, isSelected: Boolean, current: Boolean, top: Double, slot: Dp, view: ProgressView, today: LocalDate, select: () -> Unit) {
    val done = doneColor
    val planned = plannedColor
    val highlight = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val metric = view.metric
    val words = "${title(b, view.span, today)}: done ${metric.format(b.doneValue)}" +
        if (metric.planned) ", planned ${metric.format(b.plannedValue)}" else ""
    Box(
        Modifier.width(slot).fillMaxHeight()
            .clickable(onClick = select)
            .drawBehind {
                if (isSelected) drawRoundRect(highlight, cornerRadius = CornerRadius(8.dp.toPx()))
                bars(b, top, done, planned)
            }
            .clearAndSetSemantics {
                contentDescription = words
                this.selected = isSelected
                onClick { select(); true }
            },
        Alignment.BottomCenter,
    ) {
        val (first, second) = axisLabel(b.start, view.span)
        val color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        val weight = if (current) FontWeight.Bold else FontWeight.Normal
        Column(Modifier.height(LABELS).padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(first, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = weight, maxLines = 1)
            Text(second, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = weight, maxLines = 1)
        }
    }
}

/** Done at the bottom, with what is still planned on top of it. */
private fun DrawScope.bars(b: Bucket, top: Double, done: Color, planned: Color) {
    val base = (ABOVE + PLOT).toPx()
    val width = min(24.dp.toPx(), size.width * 0.6f)
    val left = (size.width - width) / 2
    fun y(value: Double) = base - (value / top).toFloat() * PLOT.toPx()
    fun bar(from: Float, to: Float, color: Color, rounded: Boolean) {
        val height = from - to
        if (height <= 0f) return
        val corner = CornerRadius(if (rounded) min(4.dp.toPx(), height) else 0f)
        drawPath(Path().apply { addRoundRect(RoundRect(Rect(left, to, left + width, from), topLeft = corner, topRight = corner)) }, color)
    }
    val more = b.total > b.doneValue
    bar(base, y(b.doneValue), done, !more)
    if (more) bar(if (b.doneValue > 0) y(b.doneValue) - 2.dp.toPx() else base, y(b.total), planned, true)
}

/** Two fingers zoom. One finger is left to the scrolling underneath. */
private fun Modifier.pinch(view: ProgressView) = pointerInput(view) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                val zoom = event.calculateZoom()
                if (zoom != 1f) view.zoom(zoom)
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}
