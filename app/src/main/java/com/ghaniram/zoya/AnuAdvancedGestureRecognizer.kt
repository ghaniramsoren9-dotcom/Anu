package com.ghaniram.zoya

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.awaitEachGesture
import androidx.compose.ui.input.pointer.awaitFirstDown
import androidx.compose.ui.input.pointer.awaitPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * In-app gesture engine for gestures Android's accessibility gesture IDs cannot
 * represent, including pinch/spread/rotate and free-form Circle/V/C/Z shapes.
 * It is deliberately opt-in on a gesture surface so normal app touches are not
 * hijacked.
 */
object AnuAdvancedGestureRecognizer {
    data class Event(
        val name: String,
        val pointers: Int = 1,
        val points: List<Offset> = emptyList()
    )

    private const val SWIPE_DISTANCE = 72f
    private const val FLICK_DISTANCE = 220f
    private const val TAP_MAX_DISTANCE = 28f
    private const val LONG_PRESS_MS = 520L
    private const val TAP_GAP_MS = 360L

    fun modifier(
        key: Any?,
        onEvent: (Event) -> Unit
    ): Modifier = Modifier.pointerInput(key) {
        var lastTapAt = 0L
        var tapCount = 0

        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val startedAt = System.currentTimeMillis()
            val paths = linkedMapOf<PointerId, MutableList<Offset>>()
            paths[down.id] = mutableListOf(down.position)
            var lastPositions = mapOf(down.id to down.position)
            var maxPointers = 1
            var hadMultiTouch = false
            var active = true

            while (active) {
                val event = awaitPointerEvent()
                val changes = event.changes
                maxPointers = maxOf(maxPointers, changes.count { it.pressed })
                if (maxPointers > 1) hadMultiTouch = true

                changes.forEach { change ->
                    if (change.pressed) {
                        paths.getOrPut(change.id) { mutableListOf(change.position) }.add(change.position)
                    }
                }
                lastPositions = changes.filter { it.pressed }.associate { it.id to it.position }
                if (changes.all { !it.pressed }) active = false
            }

            val endedAt = System.currentTimeMillis()
            val duration = endedAt - startedAt
            val primary = paths[down.id].orEmpty()
            if (primary.isEmpty()) return@awaitEachGesture

            if (maxPointers >= 2) {
                val multi = classifyMulti(paths, maxPointers, duration)
                if (multi != null) {
                    onEvent(Event(multi, maxPointers, primary))
                    return@awaitEachGesture
                }
            }

            if (!hadMultiTouch) {
                val end = primary.last()
                val start = primary.first()
                val dx = end.x - start.x
                val dy = end.y - start.y
                val distance = hypot(dx.toDouble(), dy.toDouble()).toFloat()

                if (distance <= TAP_MAX_DISTANCE) {
                    if (duration >= LONG_PRESS_MS) {
                        onEvent(Event("long_press", 1, primary))
                        return@awaitEachGesture
                    }
                    if (endedAt - lastTapAt <= TAP_GAP_MS) tapCount++ else tapCount = 1
                    lastTapAt = endedAt
                    val name = when (tapCount) {
                        1 -> "tap"
                        2 -> "double_tap"
                        else -> {
                            tapCount = 0
                            "triple_tap"
                        }
                    }
                    onEvent(Event(name, 1, primary))
                    return@awaitEachGesture
                }

                val pathLength = pathLength(primary)
                if (distance >= SWIPE_DISTANCE) {
                    val direction = directionName(dx, dy)
                    val name = if (distance >= FLICK_DISTANCE && duration < 500L) "flick_$direction" else "swipe_$direction"
                    onEvent(Event(name, 1, primary))
                } else if (pathLength > 80f) {
                    onEvent(Event("pan", 1, primary))
                } else {
                    onEvent(Event("drag", 1, primary))
                }

                classifyShape(primary)?.let { shape ->
                    if (distance < SWIPE_DISTANCE || isShapeLike(primary)) {
                        onEvent(Event(shape, 1, primary))
                    }
                }
            }
        }
    }

    private fun classifyMulti(
        paths: Map<PointerId, List<Offset>>,
        count: Int,
        duration: Long
    ): String? {
        val starts = paths.values.mapNotNull { it.firstOrNull() }
        val ends = paths.values.mapNotNull { it.lastOrNull() }
        if (starts.size < 2 || ends.size < 2) return null

        if (starts.size == 2 && ends.size >= 2) {
            val startDistance = distance(starts[0], starts[1])
            val endDistance = distance(ends[0], ends[1])
            if (startDistance > 8f) {
                val ratio = endDistance / startDistance
                if (ratio >= 1.18f) return "spread"
                if (ratio <= 0.82f) return "pinch"
                val a0 = atan2(starts[1].y - starts[0].y, starts[1].x - starts[0].x)
                val a1 = atan2(ends[1].y - ends[0].y, ends[1].x - ends[0].x)
                var delta = Math.toDegrees((a1 - a0).toDouble()).toFloat()
                while (delta > 180f) delta -= 360f
                while (delta < -180f) delta += 360f
                if (abs(delta) >= 25f) return if (delta > 0f) "rotate_clockwise" else "rotate_counterclockwise"
            }
        }

        val movement = averageMovement(starts, ends)
        if (movement >= SWIPE_DISTANCE) {
            val dx = ends.zip(starts).map { it.first.x - it.second.x }.average().toFloat()
            val dy = ends.zip(starts).map { it.first.y - it.second.y }.average().toFloat()
            val direction = directionName(dx, dy)
            if (duration >= LONG_PRESS_MS && movement < SWIPE_DISTANCE) return "${count}_finger_hold"
            return "${count}_finger_swipe_$direction"
        }

        if (duration >= LONG_PRESS_MS) return "${count}_finger_hold"
        return when (count) {
            2 -> "two_finger_tap"
            3 -> "three_finger_tap"
            4 -> "four_finger_tap"
            else -> "${count}_finger_tap"
        }
    }

    private fun classifyShape(points: List<Offset>): String? {
        if (points.size < 12) return null
        val minX = points.minOf { it.x }
        val maxX = points.maxOf { it.x }
        val minY = points.minOf { it.y }
        val maxY = points.maxOf { it.y }
        val w = maxX - minX
        val h = maxY - minY
        if (w < 55f || h < 55f) return null

        val start = points.first()
        val end = points.last()
        val closure = distance(start, end)
        val perimeter = pathLength(points)
        val compactness = closure / perimeter.coerceAtLeast(1f)
        val center = Offset((minX + maxX) / 2f, (minY + maxY) / 2f)
        val radialMean = points.map { distance(it, center) }.average().toFloat()
        val radialError = points.map { abs(distance(it, center) - radialMean) }.average().toFloat()

        if (compactness < 0.20f && abs(w - h) / maxOf(w, h) < 0.35f && radialError / radialMean.coerceAtLeast(1f) < 0.34f) {
            return "circle"
        }

        val simplified = simplify(points, maxOf(10f, minOf(w, h) * 0.06f))
        if (simplified.size < 3) return null
        val segments = simplified.zipWithNext().map { (a, b) ->
            Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
        }
        val horizontal = segments.count { abs(normalizeAngle(it)) < 25f || abs(abs(normalizeAngle(it)) - 180f) < 25f }
        val vertical = segments.count { abs(abs(normalizeAngle(it)) - 90f) < 30f }

        val first = simplified.first()
        val last = simplified.last()
        val top = minY + h * 0.28f
        val bottom = maxY - h * 0.28f
        val startTop = first.y <= top
        val endBottom = last.y >= bottom
        val startBottom = first.y >= bottom
        val endTop = last.y <= top

        if (simplified.size in 3..8 && startTop && endBottom) {
            val middle = simplified[simplified.size / 2]
            val leftBias = middle.x < center.x
            val rightBias = middle.x > center.x
            if (leftBias || rightBias) return "v"
        }
        if (horizontal >= 2 && vertical == 0 && compactness > 0.20f && !startTop && !endTop) return "c"
        if (horizontal >= 2 && segments.size >= 3 && startTop && endBottom) return "z"
        if (startBottom && endTop && horizontal >= 1) return "v"
        return null
    }

    private fun isShapeLike(points: List<Offset>): Boolean = points.size >= 16 && pathLength(points) > 120f

    private fun simplify(points: List<Offset>, epsilon: Float): List<Offset> {
        if (points.size <= 2) return points
        val out = ArrayList<Offset>()
        out += points.first()
        for (i in 1 until points.lastIndex) {
            if (distance(points[i], out.last()) >= epsilon) out += points[i]
        }
        out += points.last()
        return out
    }

    private fun pathLength(points: List<Offset>): Float = points.zipWithNext().sumOf { distance(it.first, it.second).toDouble() }.toFloat()
    private fun distance(a: Offset, b: Offset): Float = hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat()
    private fun averageMovement(starts: List<Offset>, ends: List<Offset>): Float = starts.zip(ends).map { distance(it.first, it.second) }.average().toFloat()
    private fun normalizeAngle(angle: Float): Float {
        var value = angle % 360f
        if (value > 180f) value -= 360f
        if (value < -180f) value += 360f
        return value
    }
    private fun directionName(dx: Float, dy: Float): String = if (abs(dx) >= abs(dy)) {
        if (dx >= 0f) "right" else "left"
    } else {
        if (dy >= 0f) "down" else "up"
    }
}
