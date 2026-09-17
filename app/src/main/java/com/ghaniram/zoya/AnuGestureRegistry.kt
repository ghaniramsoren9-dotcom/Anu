package com.ghaniram.zoya

import android.accessibilityservice.AccessibilityService
import android.os.Build
import java.util.concurrent.CopyOnWriteArraySet

/** Central registry for system gestures recognized by Anu. */
object AnuGestureRegistry {
    data class Event(val name: String, val gestureId: Int, val displayId: Int)

    private val listeners = CopyOnWriteArraySet<(Event) -> Unit>()

    @Volatile var lastEvent: Event? = null
        private set

    fun addListener(listener: (Event) -> Unit) { listeners += listener }
    fun removeListener(listener: (Event) -> Unit) { listeners -= listener }

    fun publish(gestureId: Int, displayId: Int = android.view.Display.DEFAULT_DISPLAY) {
        val event = Event(nameFor(gestureId), gestureId, displayId)
        lastEvent = event
        listeners.forEach { listener -> runCatching { listener(event) } }
    }

    fun nameFor(gestureId: Int): String = when (gestureId) {
        AccessibilityService.GESTURE_SWIPE_UP -> "swipe_up"
        AccessibilityService.GESTURE_SWIPE_DOWN -> "swipe_down"
        AccessibilityService.GESTURE_SWIPE_LEFT -> "swipe_left"
        AccessibilityService.GESTURE_SWIPE_RIGHT -> "swipe_right"
        AccessibilityService.GESTURE_SWIPE_LEFT_AND_RIGHT -> "swipe_left_right"
        AccessibilityService.GESTURE_SWIPE_RIGHT_AND_LEFT -> "swipe_right_left"
        AccessibilityService.GESTURE_SWIPE_UP_AND_DOWN -> "swipe_up_down"
        AccessibilityService.GESTURE_SWIPE_DOWN_AND_UP -> "swipe_down_up"
        AccessibilityService.GESTURE_SWIPE_LEFT_AND_UP -> "swipe_left_up"
        AccessibilityService.GESTURE_SWIPE_LEFT_AND_DOWN -> "swipe_left_down"
        AccessibilityService.GESTURE_SWIPE_RIGHT_AND_UP -> "swipe_right_up"
        AccessibilityService.GESTURE_SWIPE_RIGHT_AND_DOWN -> "swipe_right_down"
        AccessibilityService.GESTURE_SWIPE_UP_AND_LEFT -> "swipe_up_left"
        AccessibilityService.GESTURE_SWIPE_UP_AND_RIGHT -> "swipe_up_right"
        AccessibilityService.GESTURE_SWIPE_DOWN_AND_LEFT -> "swipe_down_left"
        AccessibilityService.GESTURE_SWIPE_DOWN_AND_RIGHT -> "swipe_down_right"
        AccessibilityService.GESTURE_DOUBLE_TAP -> "double_tap"
        AccessibilityService.GESTURE_DOUBLE_TAP_AND_HOLD -> "double_tap_and_hold"
        AccessibilityService.GESTURE_2_FINGER_SINGLE_TAP -> "two_finger_tap"
        AccessibilityService.GESTURE_2_FINGER_DOUBLE_TAP -> "two_finger_double_tap"
        AccessibilityService.GESTURE_2_FINGER_TRIPLE_TAP -> "two_finger_triple_tap"
        AccessibilityService.GESTURE_2_FINGER_DOUBLE_TAP_AND_HOLD -> "two_finger_double_tap_and_hold"
        AccessibilityService.GESTURE_2_FINGER_SWIPE_UP -> "two_finger_swipe_up"
        AccessibilityService.GESTURE_2_FINGER_SWIPE_DOWN -> "two_finger_swipe_down"
        AccessibilityService.GESTURE_2_FINGER_SWIPE_LEFT -> "two_finger_swipe_left"
        AccessibilityService.GESTURE_2_FINGER_SWIPE_RIGHT -> "two_finger_swipe_right"
        AccessibilityService.GESTURE_3_FINGER_SINGLE_TAP -> "three_finger_tap"
        AccessibilityService.GESTURE_3_FINGER_DOUBLE_TAP -> "three_finger_double_tap"
        AccessibilityService.GESTURE_3_FINGER_TRIPLE_TAP -> "three_finger_triple_tap"
        AccessibilityService.GESTURE_3_FINGER_DOUBLE_TAP_AND_HOLD -> "three_finger_double_tap_and_hold"
        AccessibilityService.GESTURE_3_FINGER_SWIPE_UP -> "three_finger_swipe_up"
        AccessibilityService.GESTURE_3_FINGER_SWIPE_DOWN -> "three_finger_swipe_down"
        AccessibilityService.GESTURE_3_FINGER_SWIPE_LEFT -> "three_finger_swipe_left"
        AccessibilityService.GESTURE_3_FINGER_SWIPE_RIGHT -> "three_finger_swipe_right"
        AccessibilityService.GESTURE_4_FINGER_SINGLE_TAP -> "four_finger_tap"
        AccessibilityService.GESTURE_4_FINGER_DOUBLE_TAP -> "four_finger_double_tap"
        AccessibilityService.GESTURE_4_FINGER_TRIPLE_TAP -> "four_finger_triple_tap"
        AccessibilityService.GESTURE_4_FINGER_DOUBLE_TAP_AND_HOLD -> "four_finger_double_tap_and_hold"
        AccessibilityService.GESTURE_4_FINGER_SWIPE_UP -> "four_finger_swipe_up"
        AccessibilityService.GESTURE_4_FINGER_SWIPE_DOWN -> "four_finger_swipe_down"
        AccessibilityService.GESTURE_4_FINGER_SWIPE_LEFT -> "four_finger_swipe_left"
        AccessibilityService.GESTURE_4_FINGER_SWIPE_RIGHT -> "four_finger_swipe_right"
        AccessibilityService.GESTURE_2_FINGER_TRIPLE_TAP_AND_HOLD -> if (Build.VERSION.SDK_INT >= 31) "two_finger_triple_tap_and_hold" else "unknown"
        AccessibilityService.GESTURE_3_FINGER_SINGLE_TAP_AND_HOLD -> if (Build.VERSION.SDK_INT >= 31) "three_finger_tap_and_hold" else "unknown"
        AccessibilityService.GESTURE_3_FINGER_TRIPLE_TAP_AND_HOLD -> if (Build.VERSION.SDK_INT >= 31) "three_finger_triple_tap_and_hold" else "unknown"
        else -> "unknown_$gestureId"
    }
}
