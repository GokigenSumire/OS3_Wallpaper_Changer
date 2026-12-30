package dev.abdus.apps.shimmer.rear

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.app.Service
import android.os.Looper
import dev.abdus.apps.shimmer.R
import android.content.Context
import android.content.Intent
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p2.PlaybackSnapshot
import dev.abdus.apps.shimmer.p2.PlaybackSnapshotStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class RearRotationServiceTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val store get() = PlaybackSnapshotStore(context, WallpaperTarget.REAR)

    @After fun reset() {
        RearGestureConfig.setEnabled(context, false)
        RearPlayback.settings(context, gestures = false)
        RearPlayback.rotate(context, false)
        store.clear()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun gestureOnlyKeepAliveForegroundsServiceAndNotificationCanDisableGestures() {
        store.save(PlaybackSnapshot(currentId = "content://rear/current", historyIds = listOf("content://rear/current")))
        RearPlayback.rotate(context, false)
        RearGestureConfig.setEnabled(context, true)
        RearPlayback.settings(context, gestures = true)
        val controller = Robolectric.buildService(RearRotationService::class.java).create()
        val service = controller.get()
        try {
            assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 1))
            val notification = shadowOf(service).lastForegroundNotification
            assertNotNull(notification)
            assertEquals("背屏手势已启用", notification.extras.getString("android.title"))
            assertEquals(listOf("关闭背屏手势"), notification.actions.map { it.title.toString() })
            service.onStartCommand(Intent().setAction(RearRotationService.ACTION_DISABLE_GESTURES), 0, 2)
            assertFalse(RearGestureConfig.enabled(context))
            assertTrue(shadowOf(service).isStoppedBySelf)
        } finally {
            controller.destroy()
        }
    }

    @Test fun noCurrentMediaNeverPromotesGestureService() {
        store.clear()
        RearPlayback.rotate(context, false)
        RearGestureConfig.setEnabled(context, true)
        RearPlayback.settings(context, gestures = true)
        val controller = Robolectric.buildService(RearRotationService::class.java).create()
        try {
            assertEquals(Service.START_NOT_STICKY, controller.get().onStartCommand(null, 0, 1))
            assertNull(shadowOf(controller.get()).lastForegroundNotification)
            assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        } finally {
            controller.destroy()
        }
    }
    @Test fun gestureServiceUsesSilentLowImportanceMonochromeNotificationAndLegacyChannelIsRemoved() {
        store.save(PlaybackSnapshot(currentId = "content://rear/current", historyIds = listOf("content://rear/current")))
        RearPlayback.rotate(context, false)
        RearGestureConfig.setEnabled(context, true)
        RearPlayback.settings(context, gestures = true)
        val controller = Robolectric.buildService(RearRotationService::class.java).create()
        try {
            controller.get().onStartCommand(null, 0, 1)
            val manager = context.getSystemService(NotificationManager::class.java)
            val channel = manager.getNotificationChannel(RearRotationService.CHANNEL)
            assertNotNull(channel)
            assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
            assertNull(channel.sound)
            assertFalse(channel.shouldVibrate())
            assertFalse(channel.canShowBadge())
            assertNull(manager.getNotificationChannel("rear_wallpaper"))
            val notification = shadowOf(controller.get()).lastForegroundNotification
            assertEquals(R.drawable.ic_launcher_monochrome, notification.smallIcon.resId)
            assertEquals(listOf("关闭背屏手势"), notification.actions.map { it.title.toString() })
        } finally {
            controller.destroy()
        }
    }

    @Test fun repeatedStartCommandsDoNotAccumulateNotificationsAndStopRemovesIt() {
        store.save(PlaybackSnapshot(currentId = "content://rear/current", historyIds = listOf("content://rear/current")))
        RearGestureConfig.setEnabled(context, false)
        RearPlayback.settings(context, gestures = false)
        RearPlayback.rotate(context, true)
        val controller = Robolectric.buildService(RearRotationService::class.java).create()
        val service = controller.get()
        try {
            assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 1))
            val manager = context.getSystemService(NotificationManager::class.java)
            val first = shadowOf(service).lastForegroundNotification
            assertEquals("背屏轮播中", first.extras.getString("android.title"))
            assertEquals(listOf("停止轮播"), first.actions.map { it.title.toString() })
            service.onStartCommand(null, 0, 2)
            assertEquals("背屏轮播中", shadowOf(service).lastForegroundNotification.extras.getString("android.title"))
            val second = shadowOf(service).lastForegroundNotification
            assertSame(first, second)
            assertEquals(1, shadowOf(manager).size())
            service.onStartCommand(Intent().setAction(RearRotationService.ACTION_STOP_ROTATION), 0, 3)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(shadowOf(service).isStoppedBySelf)
            assertTrue(shadowOf(manager).allNotifications.isEmpty())
        } finally {
            controller.destroy()
        }
    }

    @Test fun deniedNotificationPermissionDoesNotCrashForegroundService() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        store.save(PlaybackSnapshot(currentId = "content://rear/current", historyIds = listOf("content://rear/current")))
        RearPlayback.rotate(context, false)
        RearGestureConfig.setEnabled(context, true)
        RearPlayback.settings(context, gestures = true)
        val controller = Robolectric.buildService(RearRotationService::class.java).create()
        try {
            controller.get().onStartCommand(null, 0, 1)
            assertNotNull(shadowOf(controller.get()).lastForegroundNotification)
            assertFalse(shadowOf(controller.get()).isStoppedBySelf)
        } finally {
            controller.destroy()
        }
    }

    @Test fun changedStateUpdatesExistingForegroundNotificationWithoutRestart() {
        store.save(PlaybackSnapshot(currentId = "content://rear/current", historyIds = listOf("content://rear/current")))
        RearGestureConfig.setEnabled(context, true)
        RearPlayback.settings(context, gestures = true)
        RearPlayback.rotate(context, true)
        val controller = Robolectric.buildService(RearRotationService::class.java).create()
        val service = controller.get()
        try {
            assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 1))
            val first = shadowOf(service).lastForegroundNotification
            assertNotNull(first)
            val manager = context.getSystemService(NotificationManager::class.java)
            RearPlayback.rotate(context, false)
            shadowOf(Looper.getMainLooper()).idle()
            val updated = shadowOf(manager).getNotification(RearRotationService.NOTIFICATION_ID)
            assertNotNull(updated)
            assertNotEquals(first.extras.getString("android.title"), updated.extras.getString("android.title"))
            assertSame(first, shadowOf(service).lastForegroundNotification)
            assertFalse(shadowOf(service).isStoppedBySelf)
        } finally {
            controller.destroy()
        }
    }

}
