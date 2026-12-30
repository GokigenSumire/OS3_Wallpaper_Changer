package dev.abdus.apps.shimmer.rear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RearNotificationTest {
    @Test fun gestureOnlyAndRotationVariantsMatchActualState() {
        val gestureOnly = rearNotificationSpec(rotating = false, gestures = true, attention = false, message = "")
        assertEquals("背屏手势已启用", gestureOnly.title)
        assertEquals(listOf(RearNotificationAction.DISABLE_GESTURES), gestureOnly.actions)

        val rotatingBoth = rearNotificationSpec(rotating = true, gestures = true, attention = false, message = "")
        assertEquals("背屏轮播与手势运行中", rotatingBoth.title)
        assertEquals(
            listOf(RearNotificationAction.STOP_ROTATION, RearNotificationAction.DISABLE_GESTURES),
            rotatingBoth.actions,
        )

        val rotatingOnly = rearNotificationSpec(rotating = true, gestures = false, attention = false, message = "")
        assertEquals("背屏轮播中", rotatingOnly.title)
        assertEquals(listOf(RearNotificationAction.STOP_ROTATION), rotatingOnly.actions)
    }

    @Test fun connectionProblemRemainsTheOnlyAttentionNotification() {
        val problem = rearNotificationSpec(
            rotating = false,
            gestures = false,
            attention = true,
            message = "背屏请求失败，请检查连接后重试",
        )
        assertEquals("背屏连接异常", problem.title)
        assertEquals("背屏请求失败，请检查连接后重试", problem.text)
        assertTrue(problem.actions.isEmpty())
    }

    @Test fun displayPolicyAndBusyMessagesNeverChangeNotificationFingerprint() {
        val running = rearNotificationSpec(true, true, false, "正在切换背屏…")
        val settled = rearNotificationSpec(true, true, false, "背屏宿主已选中")
        assertEquals(running.fingerprint, settled.fingerprint)
        assertEquals("背屏轮播与手势运行中", settled.title)
        assertEquals("背屏手势与自动轮播运行中", settled.text)
        assertFalse(settled.text.contains("AOD"))
        assertFalse(settled.text.contains("正常亮起"))
    }

    @Test fun meaningfulStateChangesStillProduceDistinctNotifications() {
        val running = rearNotificationSpec(true, true, false, "")
        assertNotEquals(running.fingerprint, rearNotificationSpec(false, true, false, "").fingerprint)
        assertNotEquals(running.fingerprint, rearNotificationSpec(true, false, false, "").fingerprint)
        assertNotEquals(
            running.fingerprint,
            rearNotificationSpec(true, true, true, "背屏请求失败，请检查连接后重试").fingerprint,
        )
    }

    @Test fun trackerOnlyPublishesWhenFingerprintChanges() {
        val tracker = RearNotificationTracker()
        val first = rearNotificationSpec(true, true, false, "")
        assertTrue(tracker.shouldPublish(first))
        tracker.record(first)
        assertFalse(tracker.shouldPublish(first.copy()))
        assertFalse(tracker.shouldPublish(rearNotificationSpec(true, true, false, "正在切换背屏…")))
        assertTrue(tracker.shouldPublish(first.copy(text = "状态变化")))
    }

    @Test fun notificationDeliveryOnlyNotifiesExistingForegroundOnChange() {
        assertEquals(RearNotificationDelivery.START_FOREGROUND, rearNotificationDelivery(false, false))
        assertEquals(RearNotificationDelivery.START_FOREGROUND, rearNotificationDelivery(false, true))
        assertEquals(RearNotificationDelivery.NOTIFY, rearNotificationDelivery(true, true))
        assertEquals(RearNotificationDelivery.NONE, rearNotificationDelivery(true, false))
    }
}
