package dev.jackfruit.training

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Stick figures drawn from joint positions. Units are roughly centimetres, with the floor at y = 0 and y upwards.
 * Figures face right. A pose says where the hips, hands and feet are, and the knees and elbows are worked out,
 * so limbs keep their length and planted feet stay put while the figure moves.
 */

data class Point(val x: Float, val y: Float) {
    operator fun plus(o: Point) = Point(x + o.x, y + o.y)
    operator fun minus(o: Point) = Point(x - o.x, y - o.y)
    operator fun times(k: Float) = Point(x * k, y * k)
    val length get() = hypot(x, y)
}

private fun at(x: Number, y: Number) = Point(x.toFloat(), y.toFloat())

internal const val TORSO = 52f
internal const val UPPER_ARM = 30f
internal const val FOREARM = 28f
internal const val THIGH = 44f
internal const val SHIN = 44f
private const val NECK = 17f
private const val HEAD = 10f
private const val FOOT = 13f

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun mix(a: Point, b: Point, t: Float) = Point(mix(a.x, b.x, t), mix(a.y, b.y, t))
private fun radians(degrees: Float) = (degrees * PI / 180).toFloat()

/** Degrees clockwise from straight up, so 90 points forwards. */
private fun leaning(degrees: Float, length: Float) = Point(sin(radians(degrees)), cos(radians(degrees))) * length

/**
 * [lean] is the torso's angle and [head] the head's, in degrees clockwise from upright. [toes] is the angle of the feet,
 * where 90 is flat on the floor. Feet are given at the ankle. "Near" limbs are drawn darker, in front of the body.
 */
data class Pose(
    val hip: Point,
    val lean: Float,
    val nearHand: Point,
    val farHand: Point,
    val nearFoot: Point,
    val farFoot: Point,
    val head: Float = lean,
    val nearToes: Float = 90f,
    val farToes: Float = nearToes,
) {
    val shoulder get() = hip + leaning(lean, TORSO)
}

enum class Weight { None, Upright, Level, EndOn }

sealed interface Prop {
    data class Bench(val left: Float, val right: Float, val height: Float) : Prop
    /** Suspension straps hanging from [anchor], held in the hands or around the feet. */
    data class Straps(val anchor: Point, val onFeet: Boolean) : Prop
}

/**
 * A movement from [start] to [finish]. [elbows] is -1 when they bend backwards or down, for the near and then the far arm.
 * [swing] moves hands and lifted feet in an arc around the shoulder and hip, for limbs that stay straight.
 * [stiff] keeps the legs straight while the body turns about the feet. [hold] is for positions held for a time.
 */
class Figure(
    val start: Pose,
    val finish: Pose,
    val weight: Weight = Weight.None,
    val prop: Prop? = null,
    val elbows: Pair<Int, Int> = -1 to -1,
    val swing: Boolean = false,
    val stiff: Boolean = false,
    val hold: Boolean = false,
) {
    /** The pose part of the way through, with [t] from 0 to 1. */
    fun pose(t: Float): Pose {
        val a = start
        val b = finish
        val foot = mix(a.nearFoot, b.nearFoot, t)
        val legs = mix(a.hip, b.hip, t) - foot
        val hip = foot + if (stiff) legs * ((THIGH + SHIN) / legs.length) else legs
        val lean = mix(a.lean, b.lean, t)
        val shoulder = hip + leaning(lean, TORSO)
        fun move(from: Point, to: Point, fromRoot: Point, toRoot: Point, root: Point): Point {
            if (!swing || from == to) return mix(from, to, t)
            val p = from - fromRoot
            val q = to - toRoot
            val angle = mix(atan2(p.y, p.x), atan2(q.y, q.x), t)
            return root + Point(cos(angle), sin(angle)) * mix(p.length, q.length, t)
        }
        return Pose(
            hip, lean,
            move(a.nearHand, b.nearHand, a.shoulder, b.shoulder, shoulder), move(a.farHand, b.farHand, a.shoulder, b.shoulder, shoulder),
            move(a.nearFoot, b.nearFoot, a.hip, b.hip, hip), move(a.farFoot, b.farFoot, a.hip, b.hip, hip),
            mix(a.head, b.head, t), mix(a.nearToes, b.nearToes, t), mix(a.farToes, b.farToes, t),
        )
    }
}

/** How far through the movement a figure is, for a [cycle] running evenly from 0 to 1. It pauses at each end. */
fun moveAt(cycle: Float, hold: Boolean): Float {
    val (rest, there, back) = if (hold) Triple(0.12f, 0.27f, 0.85f) else Triple(0.1f, 0.45f, 0.6f)
    val t = when {
        cycle < rest -> 0f
        cycle < there -> (cycle - rest) / (there - rest)
        cycle < back -> 1f
        else -> 1 - (cycle - back) / (1 - back)
    }.coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

/** The knee or elbow between [from] and [to], for bones of length [a] and [b]. */
internal fun joint(from: Point, to: Point, a: Float, b: Float, side: Int): Point {
    val d = to - from
    val length = d.length.coerceIn(0.01f, a + b)
    val along = d * (1 / d.length.coerceAtLeast(0.01f))
    val near = (a * a - b * b + length * length) / (2 * length)
    val out = sqrt((a * a - near * near).coerceAtLeast(0f)) * side
    return from + along * near + Point(-along.y, along.x) * out
}

enum class Tone { Floor, Kit, Far, Near }

/** What to draw, in order. */
sealed interface Mark {
    val tone: Tone
    data class Line(val points: List<Point>, val width: Float, override val tone: Tone) : Mark
    data class Disc(val centre: Point, val radius: Float, override val tone: Tone) : Mark
}

class Box(val left: Float, val bottom: Float, val right: Float, val top: Float) {
    val width get() = right - left
    val height get() = top - bottom
}

private const val LIMB = 6f

private fun body(f: Figure, p: Pose): List<Mark> = buildList {
    val shoulder = p.shoulder
    fun arm(hand: Point, side: Int, tone: Tone) =
        add(Mark.Line(listOf(shoulder, joint(shoulder, hand, UPPER_ARM, FOREARM, side), hand), LIMB, tone))
    fun leg(foot: Point, toes: Float, tone: Tone) =
        add(Mark.Line(listOf(p.hip, joint(p.hip, foot, THIGH, SHIN, 1), foot, foot + leaning(toes, FOOT)), LIMB, tone))
    arm(p.farHand, f.elbows.second, Tone.Far)
    leg(p.farFoot, p.farToes, Tone.Far)
    leg(p.nearFoot, p.nearToes, Tone.Near)
    add(Mark.Line(listOf(p.hip, shoulder), LIMB + 2, Tone.Near))
    add(Mark.Disc(shoulder + leaning(p.head, NECK), HEAD, Tone.Near))
    dumbbell(f.weight, p.nearHand)
    arm(p.nearHand, f.elbows.first, Tone.Near)
}

private fun MutableList<Mark>.dumbbell(weight: Weight, hand: Point) {
    fun bar(along: Point, across: Point) {
        add(Mark.Line(listOf(hand - along, hand + along), 3f, Tone.Kit))
        for (end in listOf(hand - along, hand + along)) add(Mark.Line(listOf(end - across, end + across), 6f, Tone.Kit))
    }
    when (weight) {
        Weight.None -> {}
        Weight.Upright -> bar(at(0, 9), at(5, 0))
        Weight.Level -> bar(at(10, 0), at(0, 5))
        Weight.EndOn -> add(Mark.Disc(hand, 8f, Tone.Kit))
    }
}

fun Figure.marks(t: Float, box: Box = this.box): List<Mark> {
    val p = pose(t)
    val behind = when (prop) {
        null -> emptyList()
        is Prop.Bench -> listOf(
            Mark.Line(listOf(at(prop.left, prop.height - 3), at(prop.right, prop.height - 3)), 6f, Tone.Kit),
            Mark.Line(listOf(at(prop.left + 6, prop.height - 3), at(prop.left + 6, 0)), 3f, Tone.Kit),
            Mark.Line(listOf(at(prop.right - 6, prop.height - 3), at(prop.right - 6, 0)), 3f, Tone.Kit),
        )
        is Prop.Straps -> (if (prop.onFeet) listOf(p.farFoot, p.nearFoot) else listOf(p.farHand, p.nearHand)).distinct()
            .map { Mark.Line(listOf(prop.anchor, it), 2.5f, Tone.Kit) } +
            Mark.Line(listOf(prop.anchor - at(9, 0), prop.anchor + at(9, 0)), 5f, Tone.Kit)
    }
    return listOf(Mark.Line(listOf(at(box.left + 3, -2), at(box.right - 3, -2)), 2f, Tone.Floor)) + behind + body(this, p)
}

/** The space the whole movement needs. */
val Figure.box: Box
    get() {
        val points = (0..4).flatMap { i ->
            body(this, pose(i / 4f)).flatMap { m ->
                when (m) {
                    is Mark.Line -> m.points
                    is Mark.Disc -> listOf(m.centre - at(m.radius, m.radius), m.centre + at(m.radius, m.radius))
                }
            }
        } + when (prop) {
            null -> emptyList()
            is Prop.Bench -> listOf(at(prop.left, 0), at(prop.right, prop.height))
            is Prop.Straps -> listOf(prop.anchor)
        }
        return Box(points.minOf { it.x } - 10, -6f, points.maxOf { it.x } + 10, points.maxOf { it.y } + 6)
    }

// --- The figures ---

private fun still(p: Pose, hand: Point, foot: Point) = p.copy(nearHand = hand, farHand = hand, nearFoot = foot, farFoot = foot)
private val origin = at(0, 0)
private fun pose(hip: Point, lean: Number, head: Number = lean) = Pose(hip, lean.toFloat(), origin, origin, origin, origin, head.toFloat())

/** A body in one straight line from the feet to the shoulders, at [degrees] above the floor. [way] is 1 when the head is to the right. */
private fun straight(foot: Point, degrees: Int, hand: Point, toes: Number, way: Int = 1): Pose {
    val lean = (90f - degrees) * way
    return still(pose(foot + leaning(lean, THIGH + SHIN), lean), hand, foot).copy(nearToes = toes.toFloat(), farToes = toes.toFloat())
}

private val standing = still(pose(at(0, 91.5), 0), at(5, 86), at(0, 4))

private val gobletSquat = Figure(
    still(standing, at(15, 126), at(0, 4)),
    still(pose(at(-29, 48), 30, 15), at(13, 80), at(0, 4)),
    Weight.Upright,
)
private val romanianDeadlift = Figure(standing, still(pose(at(-20, 84), 75), at(17, 41.5), at(0, 4)), Weight.EndOn, swing = true)
private val splitSquat = Figure(
    Pose(at(0, 84), 5f, at(4, 79), at(4, 79), at(12, 4), at(-50, 47), nearToes = 90f, farToes = 260f),
    Pose(at(-8, 49), 14f, at(5, 42.5), at(5, 42.5), at(12, 4), at(-50, 47), nearToes = 90f, farToes = 260f),
    Weight.Level, Prop.Bench(-80f, -42f, 42f),
)
private val singleLegDeadlift = Figure(
    standing.copy(farFoot = at(-6, 5)),
    Pose(at(-12, 87), 80f, at(31, 39.5), at(31, 39.5), at(0, 4), at(-98.5, 77), nearToes = 90f, farToes = 190f),
    Weight.EndOn, swing = true,
)
private val pushUp = Figure(
    straight(at(-76, 12), 20, at(57, 3), 155), straight(at(-76, 12), 5, at(57, 3), 155), stiff = true,
)
private val dumbbellRow = pose(at(-20, 84), 72).copy(farHand = at(42, 45), nearFoot = at(-4, 4), farFoot = at(-14, 4)).let {
    Figure(it.copy(nearHand = at(24, 43)), it.copy(nearHand = at(1, 76)), Weight.Level, Prop.Bench(37f, 88f, 42f))
}
private val strapRow = Figure(
    straight(at(40, 5), 40, at(-19.8, 128), 45, -1), straight(at(40, 5), 62, at(-14, 119), 45, -1),
    prop = Prop.Straps(at(62, 185), onFeet = false), stiff = true,
)
private val strapLegCurl = Figure(
    still(pose(at(-10.7, 15.6), -99.5, -84), at(-5, 3), at(76, 30)).copy(nearToes = 10f, farToes = 10f),
    still(pose(at(-17, 33), -120, -84), at(-5, 3), at(25, 34)).copy(nearToes = 10f, farToes = 10f),
    prop = Prop.Straps(at(50, 180), onFeet = true),
)
private val sidePlank = straight(at(-76, 6), 11, at(86, 3), 80).let { up ->
    val top = up.copy(nearHand = up.shoulder + at(0, 57.8))
    // The hips start low while the elbow and feet stay where they are.
    Figure(top.copy(hip = at(12, 10.5), lean = 65f, head = 72f, nearHand = at(59, 90)), top, elbows = 1 to -1, stiff = true, hold = true)
}
private val deadBug = still(pose(at(7, 7), -90, -83), at(-45, 64), at(51, 51)).copy(nearToes = 20f, farToes = 20f).let {
    Figure(it, it.copy(farHand = at(-100, 20), nearFoot = at(93, 14)), swing = true)
}

val Exercise.figure: Figure?
    get() = when (this) {
        Exercise.GobletSquat -> gobletSquat
        Exercise.RomanianDeadlift -> romanianDeadlift
        Exercise.SplitSquat -> splitSquat
        Exercise.SingleLegDeadlift -> singleLegDeadlift
        Exercise.PushUp -> pushUp
        Exercise.DumbbellRow -> dumbbellRow
        Exercise.StrapRow -> strapRow
        Exercise.StrapLegCurl -> strapLegCurl
        Exercise.SidePlank -> sidePlank
        Exercise.DeadBug -> deadBug
        else -> null
    }
