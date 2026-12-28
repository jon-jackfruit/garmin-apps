package dev.jackfruit.training

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FiguresTest {
    private val figures = Exercise.entries.mapNotNull { e -> e.figure?.let { e to it } }
    private val moments = (0..20).map { it / 20f }

    @Test fun everyDescriptionHasAFigureAndTheOtherWayRound() = assertEquals(guides.keys, figures.map { it.first }.toSet())

    @Test fun handsAndFeetStayWithinReach() = figures.forEach { (e, f) ->
        moments.forEach { t ->
            val p = f.pose(t)
            for (hand in listOf(p.nearHand, p.farHand)) assertTrue((hand - p.shoulder).length <= UPPER_ARM + FOREARM + 0.6f, "$e arm at $t")
            for (foot in listOf(p.nearFoot, p.farFoot)) assertTrue((foot - p.hip).length <= THIGH + SHIN + 0.6f, "$e leg at $t")
        }
    }

    @Test fun nothingGoesThroughTheFloor() = figures.forEach { (e, f) ->
        moments.forEach { t ->
            f.marks(t).filter { it.tone != Tone.Floor }.forEach { m ->
                val lowest = when (m) {
                    is Mark.Line -> m.points.minOf { it.y }
                    is Mark.Disc -> m.centre.y - m.radius
                }
                assertTrue(lowest >= -2f, "$e at $t: $lowest")
            }
        }
    }

    @Test fun plantedFeetDoNotSlip() = figures.forEach { (e, f) ->
        if (f.start.nearFoot == f.finish.nearFoot) moments.forEach { assertTrue((f.pose(it).nearFoot - f.start.nearFoot).length < 0.01f, "$e at $it") }
    }

    @Test fun theMoveStartsAndEndsAtRestAndReachesTheFinish() = listOf(true, false).forEach { hold ->
        assertEquals(0f, moveAt(0f, hold))
        assertEquals(0f, moveAt(1f, hold))
        assertEquals(1f, moveAt(0.5f, hold))
    }
}
