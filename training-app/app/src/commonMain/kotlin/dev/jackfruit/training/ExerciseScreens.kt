@file:OptIn(ExperimentalMaterial3Api::class)

package dev.jackfruit.training

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.jackfruit.training.res.*
import dev.jackfruit.training.res.Res

@Composable
fun ExercisesScreen(state: AppState) {
    SubScreen(state, "Exercises") { modifier ->
        LazyColumn(modifier) {
            items(guides.entries.toList(), key = { it.key.name }) { (exercise, guide) ->
                ListItem(
                    headlineContent = { Text(exercise.label) },
                    supportingContent = { Text("${guide.works}\n${guide.kit}") },
                    leadingContent = { exercise.figure?.let { FigureView(it, { 1f }, Modifier.size(72.dp)) } },
                    trailingContent = { AppIcon(Res.drawable.chevron_right) },
                    modifier = Modifier.clickable { state.open(Screen.HowTo(exercise)) },
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
fun HowToScreen(state: AppState, exercise: Exercise) {
    val guide = guides[exercise] ?: return
    val figure = exercise.figure ?: return
    SubScreen(state, exercise.label) { modifier ->
        Column(
            modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            Card(Modifier.fillMaxWidth()) {
                val cycle by rememberInfiniteTransition().animateFloat(
                    0f, 1f, infiniteRepeatable(tween(if (figure.hold) 6_000 else 4_000, easing = LinearEasing)),
                )
                FigureView(
                    figure, { moveAt(cycle, figure.hold) },
                    Modifier.fillMaxWidth().height(220.dp).padding(16.dp).semantics { contentDescription = "Moving figure doing the exercise" },
                )
            }
            // Still pictures too, to study or when the phone has animations turned off.
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((name, t) in listOf(guide.ends.first to 0f, guide.ends.second to 1f)) {
                    Card(Modifier.weight(1f)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                            FigureView(figure, { t }, Modifier.fillMaxWidth().height(110.dp))
                            Text(name, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            Part("Works", guide.works)
            Part("You need", guide.kit)
            Part("Set up", guide.setup)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("What to do", style = MaterialTheme.typography.titleMedium)
                guide.steps.forEachIndexed { i, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("${i + 1}", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                        Text(step, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            Part("Common mistake", guide.mistake)
            Part("Easier", guide.easier)
            Part("Harder", guide.harder)
        }
    }
}

@Composable
private fun Part(title: String, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Draws [figure] as large as fits. [move] is read while drawing, so that an animation does not rebuild the screen. */
@Composable
fun FigureView(figure: Figure, move: () -> Float, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val box = remember(figure) { figure.box }
    Canvas(modifier) {
        val scale = minOf(size.width / box.width, size.height / box.height)
        val left = (size.width - box.width * scale) / 2
        val bottom = (size.height + box.height * scale) / 2
        fun place(p: Point) = Offset(left + (p.x - box.left) * scale, bottom - (p.y - box.bottom) * scale)
        for (mark in figure.marks(move(), box)) {
            val color = when (mark.tone) {
                Tone.Floor -> scheme.outlineVariant
                Tone.Kit -> scheme.primary
                Tone.Far -> scheme.outline
                Tone.Near -> scheme.onSurface
            }
            when (mark) {
                is Mark.Disc -> drawCircle(color, mark.radius * scale, place(mark.centre))
                is Mark.Line -> {
                    val path = Path()
                    mark.points.map(::place).forEachIndexed { i, o -> if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
                    drawPath(path, color, style = Stroke(mark.width * scale, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}
