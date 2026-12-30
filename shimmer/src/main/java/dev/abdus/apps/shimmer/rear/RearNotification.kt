package dev.abdus.apps.shimmer.rear

internal enum class RearNotificationAction { STOP_ROTATION, DISABLE_GESTURES }

internal enum class RearNotificationDelivery { START_FOREGROUND, NOTIFY, NONE }

internal fun rearNotificationDelivery(
    foregroundStarted: Boolean,
    changed: Boolean,
): RearNotificationDelivery = when {
    !foregroundStarted -> RearNotificationDelivery.START_FOREGROUND
    changed -> RearNotificationDelivery.NOTIFY
    else -> RearNotificationDelivery.NONE
}

internal data class RearNotificationSpec(
    val title: String,
    val text: String,
    val actions: List<RearNotificationAction>,
) {
    val fingerprint: String = buildString {
        append(title).append('\u001f').append(text)
        actions.forEach { append('\u001f').append(it.name) }
    }
}

internal class RearNotificationTracker {
    var lastFingerprint: String? = null
        private set

    fun shouldPublish(spec: RearNotificationSpec): Boolean = spec.fingerprint != lastFingerprint

    fun record(spec: RearNotificationSpec) {
        lastFingerprint = spec.fingerprint
    }
}

/**
 * 指纹只包含持久的运行开关和需要用户处理的异常；不包含 AOD/主屏亮灭、当前策略或切换中的文案。
 * 这些瞬态变化会在一秒轮询中反复翻转，写入通知会造成无意义的高频 notify。
 */
internal fun rearNotificationSpec(
    rotating: Boolean,
    gestures: Boolean,
    attention: Boolean,
    message: String,
): RearNotificationSpec {
    val title = when {
        attention && message.isNotBlank() -> "背屏连接异常"
        rotating && gestures -> "背屏轮播与手势运行中"
        rotating -> "背屏轮播中"
        gestures -> "背屏手势已启用"
        else -> "背屏轮播待机"
    }
    val text = when {
        attention && message.isNotBlank() -> message
        rotating && gestures -> "背屏手势与自动轮播运行中"
        rotating -> "按设定间隔切换背屏壁纸"
        gestures -> "双指双击下一张 · 双指三击上一张 · 三指双击编辑"
        else -> "按设定间隔切换背屏壁纸"
    }
    val actions = buildList {
        if (rotating) add(RearNotificationAction.STOP_ROTATION)
        if (gestures) add(RearNotificationAction.DISABLE_GESTURES)
    }
    return RearNotificationSpec(title, text, actions)
}

