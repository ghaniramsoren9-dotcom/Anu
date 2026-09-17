package com.ghaniram.zoya

import android.accessibilityservice.AccessibilityGestureEvent

/**
 * Executes Anu's multi-finger system gestures.
 *
 * One-finger gestures are intentionally never consumed here so normal Android
 * touch/scroll behaviour remains untouched. Multi-finger gestures are handled
 * only after Android has classified the gesture.
 */
object AnuSystemGestureEngine {
    fun handle(service: AccessibilityControlService, event: AccessibilityGestureEvent): Boolean {
        AnuGestureRegistry.publish(event.gestureId, event.displayId)
        val name = AnuGestureRegistry.nameFor(event.gestureId)
        if (!name.startsWith("two_finger_") &&
            !name.startsWith("three_finger_") &&
            !name.startsWith("four_finger_")) {
            return false
        }

        return when (name) {
            "two_finger_tap" -> service.globalAction("back")
            "two_finger_double_tap" -> service.globalAction("notifications")
            "two_finger_triple_tap" -> service.globalAction("lock")
            "two_finger_double_tap_and_hold" -> service.globalAction("quicksettings")
            "two_finger_triple_tap_and_hold" -> service.globalAction("recents")

            "three_finger_tap" -> service.globalAction("home")
            "three_finger_double_tap" -> service.globalAction("quicksettings")
            "three_finger_triple_tap" -> service.globalAction("notifications")
            "three_finger_tap_and_hold" -> service.globalAction("back")
            "three_finger_triple_tap_and_hold" -> service.globalAction("recents")

            "four_finger_tap" -> service.globalAction("recents")
            "four_finger_double_tap" -> service.globalAction("lock")
            "four_finger_triple_tap" -> service.globalAction("home")
            "four_finger_double_tap_and_hold" -> service.globalAction("notifications")

            "two_finger_swipe_up", "three_finger_swipe_up", "four_finger_swipe_up" -> service.scroll("up")
            "two_finger_swipe_down", "three_finger_swipe_down", "four_finger_swipe_down" -> service.scroll("down")
            "two_finger_swipe_left", "three_finger_swipe_left", "four_finger_swipe_left" -> service.scroll("left")
            "two_finger_swipe_right", "three_finger_swipe_right", "four_finger_swipe_right" -> service.scroll("right")

            else -> false
        }
    }
}
