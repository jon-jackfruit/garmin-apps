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

/** What the straps hold. */
enum class Hold { Hands, Feet, FarFoot }

sealed interface Prop {
    data class Bench(val left: Float, val right: Float, val height: Float) : Prop
    /** Suspension straps hanging from [anchor]. */
    data class Straps(val anchor: Point, val hold: Hold) : Prop
    /** A pull-up bar seen from its end. */
    data class Bar(val at: Point) : Prop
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
            val begin = atan2(p.y, p.x)
            val turn = atan2(q.y, q.x) - begin
            // The short way round.
            val angle = begin + t * if (turn > PI) turn - 2 * PI.toFloat() else if (turn < -PI) turn + 2 * PI.toFloat() else turn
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
        is Prop.Straps -> when (prop.hold) {
            Hold.Hands -> listOf(p.farHand, p.nearHand)
            Hold.Feet -> listOf(p.farFoot, p.nearFoot)
            Hold.FarFoot -> listOf(p.farFoot)
        }.distinct().map { Mark.Line(listOf(prop.anchor, it), 2.5f, Tone.Kit) } +
            Mark.Line(listOf(prop.anchor - at(9, 0), prop.anchor + at(9, 0)), 5f, Tone.Kit)
        is Prop.Bar -> listOf(Mark.Line(listOf(prop.at, prop.at + at(0, 22)), 3f, Tone.Kit), Mark.Disc(prop.at, 5f, Tone.Kit))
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
            is Prop.Bar -> listOf(prop.at + at(0, 22))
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
    prop = Prop.Straps(at(62, 185), Hold.Hands), stiff = true,
)
private val strapLegCurl = Figure(
    still(pose(at(-10.7, 15.6), -99.5, -84), at(-5, 3), at(76, 30)).copy(nearToes = 10f, farToes = 10f),
    still(pose(at(-17, 33), -120, -84), at(-5, 3), at(25, 34)).copy(nearToes = 10f, farToes = 10f),
    prop = Prop.Straps(at(50, 180), Hold.Feet),
)
private val sidePlank = straight(at(-76, 6), 11, at(86, 3), 80).let { up ->
    val top = up.copy(nearHand = up.shoulder + at(0, 57.8))
    // The hips start low while the elbow and feet stay where they are.
    Figure(top.copy(hip = at(12, 10.5), lean = 65f, head = 72f, nearHand = at(59, 90)), top, elbows = 1 to -1, stiff = true, hold = true)
}
private val deadBug = still(pose(at(7, 7), -90, -83), at(-45, 64), at(51, 51)).copy(nearToes = 20f, farToes = 20f).let {
    Figure(it, it.copy(farHand = at(-100, 20), nearFoot = at(93, 14)), swing = true)
}

private val squat = Figure(standing, still(pose(at(-29, 48), 30, 15), at(52, 104), at(0, 4)), swing = true)
private val lunge = Figure(
    standing,
    Pose(at(-4, 50), 5f, at(1, 44.5), at(1, 44.5), at(34, 4), at(-40, 11), nearToes = 90f, farToes = 140f),
    Weight.Level,
)
private val stepUp = Figure(
    Pose(at(0, 88), 6f, at(6, 82.5), at(6, 82.5), at(36, 44), at(-4, 4), nearToes = 90f),
    Pose(at(34, 131.5), 0f, at(38, 126), at(38, 126), at(36, 44), at(32, 44), nearToes = 90f),
    Weight.Level, Prop.Bench(22f, 72f, 40f),
)
private val strapSplitSquat = Figure(
    Pose(at(0, 84), 5f, at(20, 118), at(20, 118), at(12, 4), at(-50, 47), nearToes = 90f, farToes = 260f),
    Pose(at(-8, 49), 14f, at(24, 84), at(24, 84), at(12, 4), at(-50, 47), nearToes = 90f, farToes = 260f),
    prop = Prop.Straps(at(-50, 175), Hold.FarFoot),
)
private val bridge = still(pose(at(7, 7), -90, -84), at(11.4, 4), at(38, 4))
private val bridgeUp = still(pose(at(0.9, 31.4), -118, -84), at(11.4, 4), at(38, 4))
private val hipRaise = Figure(bridge, bridgeUp)
private val singleLegHipRaise = Figure(
    bridge.copy(farFoot = at(84, 48), farToes = 25f), bridgeUp.copy(farFoot = at(78, 72.5), farToes = 25f),
)
private val shoulderPress = Figure(
    still(standing, at(15, 146), at(0, 4)), still(standing, at(3, 201), at(0, 4)), Weight.EndOn,
)
private val benchPress = pose(at(7, 47), -90, -88).let {
    Figure(still(it, at(-44, 104.5), at(34, 4)), still(it, at(-36, 62), at(34, 4)), Weight.EndOn, Prop.Bench(-68f, 14f, 42f))
}
private val pikePushUp = Figure(
    still(pose(at(-12, 88), 130), at(50, 3), at(-42, 11)).copy(nearToes = 145f, farToes = 145f),
    still(pose(at(-6, 77), 142), at(50, 3), at(-42, 11)).copy(nearToes = 145f, farToes = 145f),
)
private val strapPushUp = Figure(
    straight(at(-76, 12), 31, at(44, 27), 155), straight(at(-76, 12), 18, at(50, 29), 155),
    prop = Prop.Straps(at(48, 180), Hold.Hands), stiff = true,
)
private val pullUp = Figure(
    still(pose(at(0, 95), 0), at(3, 204.5), at(-28, 24)).copy(nearToes = 200f, farToes = 200f),
    still(pose(at(-6, 148), -6, 0), at(3, 204.5), at(-38, 78)).copy(nearToes = 200f, farToes = 200f),
    prop = Prop.Bar(at(3, 204.5)),
)
private val bicepsCurl = Figure(standing, still(standing, at(24, 127), at(0, 4)), Weight.EndOn)
private val onToes = still(pose(at(3, 101.5), 0), at(8, 96), at(3, 14)).copy(nearToes = 140f, farToes = 140f)
private val calfRaise = Figure(standing, onToes)
private val singleLegCalfRaise = Figure(
    standing.copy(farFoot = at(-26, 42), farToes = 190f), onToes.copy(farFoot = at(-23, 52), farToes = 190f),
)
private val plank = straight(at(-76, 12), 9, at(90, 4), 155).let {
    Figure(it.copy(hip = at(14, 14.6), lean = 68f, head = 75f), it, stiff = true, hold = true)
}
private val birdDog = still(pose(at(-20, 48), 78), at(33, 3), at(-64, 5)).copy(nearToes = 265f, farToes = 265f).let {
    Figure(it, it.copy(farHand = at(87, 70), nearFoot = at(-106, 60), nearToes = 190f), swing = true)
}
private val strapKneeTuck = Figure(
    straight(at(-76, 32), 11, at(61, 3), 175),
    still(pose(at(11.3, 72.2), 107, 100), at(61, 3), at(-10, 34)).copy(nearToes = 175f, farToes = 175f),
    prop = Prop.Straps(at(-43, 180), Hold.Feet),
)

/** Every exercise has one. */
val Exercise.figure: Figure
    get() = when (this) {
        Exercise.Squat -> squat
        Exercise.Lunge -> lunge
        Exercise.StepUp -> stepUp
        Exercise.StrapSplitSquat -> strapSplitSquat
        Exercise.HipRaise -> hipRaise
        Exercise.SingleLegHipRaise -> singleLegHipRaise
        Exercise.ShoulderPress -> shoulderPress
        Exercise.BenchPress -> benchPress
        Exercise.PikePushUp -> pikePushUp
        Exercise.StrapPushUp -> strapPushUp
        Exercise.PullUp -> pullUp
        Exercise.BicepsCurl -> bicepsCurl
        Exercise.CalfRaise -> calfRaise
        Exercise.SingleLegCalfRaise -> singleLegCalfRaise
        Exercise.Plank -> plank
        Exercise.BirdDog -> birdDog
        Exercise.StrapKneeTuck -> strapKneeTuck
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
    }
