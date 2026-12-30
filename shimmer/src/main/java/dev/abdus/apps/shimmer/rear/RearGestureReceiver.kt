package dev.abdus.apps.shimmer.rear

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import dev.abdus.apps.shimmer.p0.P0Diagnostics
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p2.PlaybackSnapshotStore

internal fun rearEditRequest(context: Context, currentId: String?): Intent {
    val app = context.applicationContext
    return Intent(app, RearEditActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(RearEditActivity.EXTRA_TOKEN, RearGestureConfig.token(app))
        .apply { currentId?.let { putExtra(RearGestureConfig.EXTRA_ITEM_ID, it) } }
}

/**
 * P13 手势入口。只接受本应用 MRC 对应的显式包名广播与安装级随机令牌；
 * 不接收任意 action，不把 intent 中的 URI、路径或图片内容当作命令参数。
 */
class RearGestureReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val command = RearGesturePolicy.accept(
            action = intent.action,
            targetPackage = intent.getPackage(),
            expectedPackage = context.packageName,
            version = intent.getIntExtra(RearGestureConfig.EXTRA_VERSION, 0),
            token = intent.getStringExtra(RearGestureConfig.EXTRA_TOKEN),
            expectedToken = RearGestureConfig.token(context),
            gesture = intent.getStringExtra(RearGestureConfig.EXTRA_GESTURE),
        ) ?: return
        synchronized(cooldown) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastDispatchAt in 0L..MIN_INTERVAL_MS) return
            lastDispatchAt = now
        }
        P0Diagnostics.event("P13_REAR_GESTURE", "RECEIVED", "gesture=${command.wire}")
        if (command == RearGestureCommand.EDIT) {
            launchEdit(context)
            runCatching { RearPlayback.syncService(context.applicationContext) }
            return
        }
        val action = if (command == RearGestureCommand.NEXT) RearAction.NEXT else RearAction.PREVIOUS
        // 先启动 IO 切换再刷新保活服务，避免主线程上的服务/策略刷新占用关键路径；
        // 队列与宿主切换在 IO 作用域继续执行，不能让 goAsync 的长耗时工作撞上前台广播超时。
        try {
            RearPlayback.request(context.applicationContext, action)
        } catch (_: RuntimeException) {
        }
        runCatching { RearPlayback.syncService(context.applicationContext) }
        P0Diagnostics.event("P13_REAR_GESTURE", "DISPATCHED", "gesture=${command.wire}")
    }

    private fun launchEdit(context: Context) {
        val app = context.applicationContext
        val currentId = PlaybackSnapshotStore(app, WallpaperTarget.REAR).load()?.currentId
        val request = rearEditRequest(app, currentId)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                val creatorOptions = ActivityOptions.makeBasic()
                    .setPendingIntentCreatorBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS,
                    )
                    .toBundle()
                val pending = PendingIntent.getActivity(
                    app,
                    EDIT_REQUEST_CODE,
                    request,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    creatorOptions,
                )
                // 仅在已校验令牌的背屏三指手势后请求一次后台启动；Android 17 上普通
                // startActivity 与仅前台服务都会被后台启动限制拦截。
                val senderOptions = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS,
                    )
                    .toBundle()
                app.startIntentSender(pending.intentSender, null, 0, 0, 0, senderOptions)
            } else {
                app.startActivity(request)
            }
            P0Diagnostics.event("P13_REAR_GESTURE", "EDIT_LAUNCHED", "item=${currentId != null}")
        } catch (_: Exception) {
            // Android 可能拒绝后台启动；不伪造编辑已打开，也不修改任何数据。
            P0Diagnostics.event("P13_REAR_GESTURE", "EDIT_LAUNCH_DENIED")
        }
    }

    private companion object {
        val cooldown = Any()
        var lastDispatchAt = 0L
        const val MIN_INTERVAL_MS = 140L
        const val EDIT_REQUEST_CODE = 13102
    }
}
