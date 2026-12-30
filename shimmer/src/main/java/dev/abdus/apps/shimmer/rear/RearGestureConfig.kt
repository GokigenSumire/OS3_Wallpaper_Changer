package dev.abdus.apps.shimmer.rear

import android.content.Context
import java.security.SecureRandom

/**
 * P13 背屏手势的安装级身份。令牌只存在本应用私有偏好和本应用生成的 MRC 中，
 * 仅用于让配套 REAREye 识别“这是本应用当前壁纸”，不作为业务授权或跨应用认证。
 */
internal data class RearGestureMarker(
    val packageName: String,
    val token: String,
    val enabled: Boolean,
) {
    init {
        require(packageName.matches(Regex("[A-Za-z0-9_.]+"))) { "Invalid target package" }
        require(token.matches(Regex("[0-9a-f]{32}"))) { "Invalid gesture token" }
    }

    fun digestMaterial(): String = "$packageName|$token|${if (enabled) 1 else 0}"

    /** MAML 只在宿主进程可读，不向日志、通知或测试卡输出令牌。 */
    fun xmlVars(): String {
        val visibility = if (enabled) 1 else 0
        return """
            <Var name="${RearGestureConfig.VAR_ENABLED}" type="number" expression="$visibility" const="true"/>
            <Var name="${RearGestureConfig.VAR_PACKAGE}" type="string" expression="'$packageName'" const="true"/>
            <Var name="${RearGestureConfig.VAR_TOKEN}" type="string" expression="'$token'" const="true"/>
        """.trimIndent()
    }

    fun xmlButton(width: String, height: String, x: String = "0", y: String = "0"): String =
        """<Button name="${RearGestureConfig.MARKER_ELEMENT}" w="$width" h="$height" x="$x" y="$y" interceptTouch="true" visibility="#${RearGestureConfig.VAR_ENABLED}"/>"""
}

internal enum class RearGestureCommand(val wire: String) {
    NEXT(RearGestureConfig.GESTURE_NEXT),
    PREVIOUS(RearGestureConfig.GESTURE_PREVIOUS),
    EDIT(RearGestureConfig.GESTURE_EDIT);

    companion object {
        fun parse(value: String?): RearGestureCommand? = entries.firstOrNull { it.wire == value }
    }
}

internal object RearGesturePolicy {
    fun accept(
        action: String?,
        targetPackage: String?,
        expectedPackage: String,
        version: Int,
        token: String?,
        expectedToken: String,
        gesture: String?,
    ): RearGestureCommand? {
        if (action != RearGestureConfig.ACTION) return null
        if (targetPackage != expectedPackage) return null
        if (version != RearGestureConfig.PROTOCOL_VERSION) return null
        if (!RearGestureConfig.validToken(token, expectedToken)) return null
        return RearGestureCommand.parse(gesture)
    }
}

internal object RearGestureConfig {
    const val ACTION = "dev.abdus.apps.shimmer.action.REAR_GESTURE"
    const val EXTRA_GESTURE = "dev.abdus.apps.shimmer.extra.REAR_GESTURE"
    const val EXTRA_TOKEN = "dev.abdus.apps.shimmer.extra.REAR_TOKEN"
    const val EXTRA_VERSION = "dev.abdus.apps.shimmer.extra.REAR_GESTURE_VERSION"
    const val EXTRA_ITEM_ID = "dev.abdus.apps.shimmer.extra.REAR_ITEM_ID"
    const val GESTURE_NEXT = "next"
    const val GESTURE_PREVIOUS = "previous"
    const val GESTURE_EDIT = "edit"
    const val PROTOCOL_VERSION = 1

    const val MARKER_ELEMENT = "os3RearGesture"
    const val VAR_ENABLED = "os3RearGestureEnabled"
    const val VAR_PACKAGE = "os3RearGesturePackage"
    const val VAR_TOKEN = "os3RearGestureToken"

    private const val PREFS = "rear_gesture"
    private const val KEY_TOKEN = "token"
    private const val ROTATION_PREFS = "rear_rotation"
    private const val KEY_ENABLED = "gestures"

    private val tokenLock = Any()

    fun token(context: Context): String = synchronized(tokenLock) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_TOKEN, null)
        if (existing != null && existing.matches(Regex("[0-9a-f]{32}"))) return@synchronized existing
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        val created = bytes.joinToString("") { "%02x".format(it) }
        check(prefs.edit().putString(KEY_TOKEN, created).commit()) { "Cannot store gesture token" }
        created
    }

    fun enabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(ROTATION_PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(ROTATION_PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun marker(context: Context): RearGestureMarker =
        RearGestureMarker(context.packageName, token(context), enabled(context))

    fun validToken(actual: String?, expected: String): Boolean {
        if (actual.isNullOrEmpty() || expected.isEmpty()) return false
        return java.security.MessageDigest.isEqual(actual.toByteArray(Charsets.UTF_8), expected.toByteArray(Charsets.UTF_8))
    }
}
