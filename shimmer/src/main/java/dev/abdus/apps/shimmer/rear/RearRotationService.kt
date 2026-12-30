package dev.abdus.apps.shimmer.rear

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Display
import dev.abdus.apps.shimmer.MainActivity
import dev.abdus.apps.shimmer.R
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p2.PlaybackSnapshotStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 背屏轮播与手势保活服务。自动轮播的唯一时钟是 REAR ScheduleCoordinator；
 * 本服务只维持前台生命周期、响应显示状态变化并更新去重后的单条通知；通知不反映 AOD/亮灭瞬态。
 */
class RearRotationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val tracker = RearNotificationTracker()
    private var jobsStarted = false
    private var foregroundStarted = false
    private var displayManager: DisplayManager? = null
    private var displayListener: DisplayManager.DisplayListener? = null
    private var screenReceiver: BroadcastReceiver? = null

    private val displayCallback = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = refreshPolicy()
        override fun onDisplayRemoved(displayId: Int) = refreshPolicy()
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) refreshPolicy()
        }
    }

    private val screenCallback = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = refreshPolicy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        RearPlayback.init(applicationContext)
        registerDisplayStateObservers()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        RearPlayback.init(applicationContext)
        when (intent?.action) {
            ACTION_DISABLE_GESTURES -> {
                RearGestureConfig.setEnabled(this, false)
                RearPlayback.settings(this, gestures = false)
                if (!RearPlayback.status.value.rotating) {
                    finishAndStop()
                    return START_NOT_STICKY
                }
            }
            ACTION_STOP_ROTATION, ACTION_STOP -> {
                RearPlayback.rotate(this, false)
                if (!RearPlayback.keepAliveNeeded(this)) {
                    finishAndStop()
                    return START_NOT_STICKY
                }
            }
        }
        if (!RearPlayback.keepAliveNeeded(this)) {
            RearPlayback.stopped()
            finishAndStop()
            return START_NOT_STICKY
        }
        return try {
            ensureChannel()
            RearPlayback.refreshPolicy(applicationContext)
            publishForeground()
            if (!jobsStarted) {
                jobsStarted = true
                startLifecycleLoops()
            }
            if (RearPlayback.keepAliveNeeded(this)) START_STICKY else START_NOT_STICKY
        } catch (_: RuntimeException) {
            RearPlayback.stopped()
            finishAndStop()
            START_NOT_STICKY
        }
    }

    private fun startLifecycleLoops() {
        scope.launch {
            RearPlayback.status.collectLatest {
                updateStatusNotification()
                if (!RearPlayback.keepAliveNeeded(applicationContext)) stopSelf()
            }
        }
        scope.launch {
            while (isActive) {
                delay(POLICY_POLL_MILLIS)
                refreshPolicy()
            }
        }
        scope.launch {
            while (isActive) {
                delay(KEEPALIVE_WATCHDOG_MILLIS)
                if (!RearPlayback.keepAliveNeeded(applicationContext)) {
                    stopSelf()
                    break
                }
            }
        }
    }

    private fun refreshPolicy() {
        if (!RearPlayback.keepAliveNeeded(applicationContext)) return
        RearPlayback.refreshPolicy(applicationContext)
        updateStatusNotification()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        runCatching {
            if (manager.getNotificationChannel(LEGACY_CHANNEL) != null) {
                manager.deleteNotificationChannel(LEGACY_CHANNEL)
            }
        }
        val channel = NotificationChannel(CHANNEL, "背屏保活", NotificationManager.IMPORTANCE_LOW).apply {
            description = "背屏轮播与手势保活，静默无振动"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun currentSpec(): RearNotificationSpec {
        val status = RearPlayback.status.value
        return rearNotificationSpec(
            rotating = status.rotating,
            gestures = RearGestureConfig.enabled(this),
            attention = status.attention,
            message = status.message,
        )
    }

    /** Starts foreground once, then only notifies when the state fingerprint actually changes. */
    private fun publishForeground() {
        val spec = currentSpec()
        when (rearNotificationDelivery(foregroundStarted, tracker.shouldPublish(spec))) {
            RearNotificationDelivery.START_FOREGROUND -> {
                val notification = buildNotification(spec)
                startForeground(NOTIFICATION_ID, notification)
                foregroundStarted = true
                tracker.record(spec)
            }
            RearNotificationDelivery.NOTIFY -> updateStatusNotification(spec)
            RearNotificationDelivery.NONE -> Unit
        }
    }

    private fun updateStatusNotification(spec: RearNotificationSpec = currentSpec()) {
        if (!foregroundStarted) return
        if (!tracker.shouldPublish(spec)) return
        tracker.record(spec)
        val notification = buildNotification(spec)
        runCatching {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }.onFailure {
            // POST_NOTIFICATIONS denial or vendor policy must not crash the keepalive service.
        }
    }

    private fun buildNotification(spec: RearNotificationSpec): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP,
            ),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(spec.title)
            .setContentText(spec.text)
            .setStyle(Notification.BigTextStyle().bigText(spec.text))
            .setContentIntent(open)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(true)
        spec.actions.forEach { action ->
            when (action) {
                RearNotificationAction.STOP_ROTATION -> builder.addAction(
                    Notification.Action.Builder(
                        null,
                        "停止轮播",
                        PendingIntent.getService(
                            this, 1,
                            Intent(this, RearRotationService::class.java).setAction(ACTION_STOP_ROTATION),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        ),
                    ).build(),
                )
                RearNotificationAction.DISABLE_GESTURES -> builder.addAction(
                    Notification.Action.Builder(
                        null,
                        "关闭背屏手势",
                        PendingIntent.getService(
                            this, 2,
                            Intent(this, RearRotationService::class.java).setAction(ACTION_DISABLE_GESTURES),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        ),
                    ).build(),
                )
            }
        }
        return builder.build()
    }

    private fun registerDisplayStateObservers() {
        val dm = getSystemService(DisplayManager::class.java)
        displayManager = dm
        displayListener = displayCallback
        runCatching { dm.registerDisplayListener(displayCallback, Handler(Looper.getMainLooper())) }
        val receiver = screenCallback
        screenReceiver = receiver
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching { registerReceiver(receiver, filter) }
    }

    private fun unregisterDisplayStateObservers() {
        displayManager?.let { dm ->
            displayListener?.let { runCatching { dm.unregisterDisplayListener(it) } }
        }
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        displayManager = null
        displayListener = null
        screenReceiver = null
    }

    private fun finishAndStop() {
        RearScheduleDispatcher.unregister()
        stopForeground(STOP_FOREGROUND_REMOVE)
        runCatching { getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID) }
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        unregisterDisplayStateObservers()
        RearScheduleDispatcher.unregister()
        RearPlayback.stopped()
        stopForeground(STOP_FOREGROUND_REMOVE)
        runCatching { getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID) }
        foregroundStarted = false
        jobsStarted = false
        isRunning = false
        super.onDestroy()
    }

    companion object {
        @Volatile internal var isRunning: Boolean = false
            private set
        const val ACTION_DISABLE_GESTURES = "personal.wallpaper.os3.rear.DISABLE_GESTURES"
        const val ACTION_STOP_ROTATION = "personal.wallpaper.os3.rear.STOP_ROTATION"
        const val ACTION_STOP = "personal.wallpaper.os3.rear.STOP"
        const val CHANNEL = "rear_wallpaper_keepalive_v2"
        private const val LEGACY_CHANNEL = "rear_wallpaper"
        const val NOTIFICATION_ID = 13101
        private const val POLICY_POLL_MILLIS = 1_000L
        private const val KEEPALIVE_WATCHDOG_MILLIS = 15_000L
    }
}
