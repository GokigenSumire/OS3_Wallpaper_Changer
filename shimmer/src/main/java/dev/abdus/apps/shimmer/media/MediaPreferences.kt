package dev.abdus.apps.shimmer.media

import android.content.Context
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import java.security.MessageDigest

object MediaPreferences {
    private const val FILE = "p11_media"
    private const val MODE = "motion_mode"
    private const val ITEM_FILE = "p11_item_sound"
    private fun itemKey(uri: String, target: WallpaperTarget): String = target.name + ":" +
        MessageDigest.getInstance("SHA-256").digest(uri.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    fun itemSoundEnabled(context: Context, uri: String, target: WallpaperTarget): Boolean = try {
        context.getSharedPreferences(ITEM_FILE, Context.MODE_PRIVATE).getBoolean(itemKey(uri, target), true)
    } catch (_: ClassCastException) { false }
    fun setItemSoundEnabled(context: Context, uri: String, target: WallpaperTarget, enabled: Boolean) {
        require(uri.isNotBlank())
        context.getSharedPreferences(ITEM_FILE, Context.MODE_PRIVATE).edit().putBoolean(itemKey(uri, target), enabled).apply()
        MediaPlaybackOwner.settingsChanged()
    }
    /** UI observes both global switches and item overrides without opening original media. */
    fun observeSound(context: Context, changed: () -> Unit): () -> Unit {
        val global = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val items = context.getSharedPreferences(ITEM_FILE, Context.MODE_PRIVATE)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> changed() }
        global.registerOnSharedPreferenceChangeListener(listener)
        items.registerOnSharedPreferenceChangeListener(listener)
        return { global.unregisterOnSharedPreferenceChangeListener(listener); items.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    private fun soundKey(kind: MediaKind): String = when (kind) {
        MediaKind.VIDEO -> "video_sound"
        MediaKind.MOTION_PHOTO -> "motion_sound"
        else -> "still_sound"
    }
    private fun key(name: String, target: WallpaperTarget) = "${target.name}:$name"
    private fun store(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    /** 未设置的目标沿用127共享值；新写入只改目标键，另一边的兼容基线保持。 */
    private fun bool(context: Context, name: String, default: Boolean, target: WallpaperTarget): Boolean = try {
        val prefs = store(context)
        prefs.getBoolean(if (prefs.contains(key(name, target))) key(name, target) else name, default)
    } catch (_: ClassCastException) { default }
    private fun text(context: Context, name: String, default: String, target: WallpaperTarget): String = try {
        val prefs = store(context)
        prefs.getString(if (prefs.contains(key(name, target))) key(name, target) else name, default) ?: default
    } catch (_: ClassCastException) { default }
    private fun number(context: Context, name: String, target: WallpaperTarget): Int = try {
        val prefs = store(context)
        prefs.getInt(if (prefs.contains(key(name, target))) key(name, target) else name, 0)
    } catch (_: ClassCastException) { 0 }
    fun soundEnabled(context: Context, kind: MediaKind, target: WallpaperTarget = WallpaperTarget.HOME): Boolean =
        target != WallpaperTarget.REAR && kind != MediaKind.IMAGE && bool(context, soundKey(kind), false, target)
    fun setSoundEnabled(context: Context, kind: MediaKind, enabled: Boolean, target: WallpaperTarget = WallpaperTarget.HOME) {
        if (kind == MediaKind.IMAGE) return
        store(context).edit().putBoolean(key(soundKey(kind), target), enabled).apply()
        MediaSoundService.sync(context)
        MediaPlaybackOwner.settingsChanged()
    }
    fun anySoundEnabled(context: Context): Boolean = WallpaperTarget.values().any { target ->
        soundEnabled(context, MediaKind.VIDEO, target) || soundEnabled(context, MediaKind.MOTION_PHOTO, target)
    }
    fun disableAllSound(context: Context) {
        store(context).edit().apply {
            WallpaperTarget.values().forEach { target ->
                listOf(MediaKind.VIDEO, MediaKind.MOTION_PHOTO).forEach { putBoolean(key(soundKey(it), target), false) }
            }
        }.apply()
        MediaSoundService.sync(context)
        MediaPlaybackOwner.settingsChanged()
    }
    fun restartOnLock(context: Context, target: WallpaperTarget = WallpaperTarget.HOME) = bool(context, "restart_on_lock", false, target)
    fun restartOnUnlock(context: Context, target: WallpaperTarget = WallpaperTarget.HOME) = bool(context, "restart_on_unlock", false, target)
    fun setRestartOnLock(context: Context, value: Boolean, target: WallpaperTarget = WallpaperTarget.HOME) {
        store(context).edit().apply { putBoolean(key("restart_on_lock", target), value); if (value) putBoolean(key("restart_enabled", target), true) }.apply()
    }
    fun setRestartOnUnlock(context: Context, value: Boolean, target: WallpaperTarget = WallpaperTarget.HOME) {
        store(context).edit().apply { putBoolean(key("restart_on_unlock", target), value); if (value) putBoolean(key("restart_enabled", target), true) }.apply()
    }
    fun restartSettings(context: Context, target: WallpaperTarget = WallpaperTarget.HOME): MediaRestartSettings {
        val lock = restartOnLock(context, target); val unlock = restartOnUnlock(context, target)
        val enabled = bool(context, "restart_enabled", lock || unlock, target)
        return MediaRestartSettings(enabled, true, true)
    }
    fun setRestartSettings(context: Context, settings: MediaRestartSettings, target: WallpaperTarget = WallpaperTarget.HOME) {
        store(context).edit().putBoolean(key("restart_enabled", target), settings.enabled)
            .putBoolean(key("restart_on_lock", target), true).putBoolean(key("restart_on_unlock", target), true).apply()
    }
    private fun modeKey(kind: MediaKind) = if (kind == MediaKind.VIDEO) "video_mode" else MODE
    fun playbackMode(context: Context, kind: MediaKind, target: WallpaperTarget = WallpaperTarget.HOME): MotionMode = runCatching {
        MotionMode.valueOf(text(context, modeKey(kind), MotionMode.LOOP.name, target))
    }.getOrDefault(MotionMode.LOOP)
    fun setPlaybackMode(context: Context, kind: MediaKind, mode: MotionMode, target: WallpaperTarget = WallpaperTarget.HOME) {
        if (kind == MediaKind.IMAGE) return
        store(context).edit().putString(key(modeKey(kind), target), mode.name)
            .putInt(key(countKey(kind), target), if (mode == MotionMode.ONCE) 1 else 0).apply()
        MediaPlaybackOwner.settingsChanged()
    }
    private fun countKey(kind: MediaKind) = if (kind == MediaKind.VIDEO) "video_repeat_count" else "motion_repeat_count"
    /** Total plays, including the first. Zero is unlimited; old LOOP/ONCE/STILL values retain their meaning. */
    fun playbackCount(context: Context, kind: MediaKind, target: WallpaperTarget = WallpaperTarget.HOME): Int = when (playbackMode(context, kind, target)) {
        MotionMode.STILL -> 0
        MotionMode.ONCE -> 1
        MotionMode.LOOP -> number(context, countKey(kind), target).takeIf { it in 2..MAX_PLAY_COUNT } ?: 0
    }
    const val MAX_PLAY_COUNT = 999
    fun setPlaybackCount(context: Context, kind: MediaKind, count: Int, target: WallpaperTarget = WallpaperTarget.HOME) {
        require(count in 0..MAX_PLAY_COUNT)
        if (kind == MediaKind.IMAGE) return
        store(context).edit().putString(key(modeKey(kind), target), if (count == 1) MotionMode.ONCE.name else MotionMode.LOOP.name)
            .putInt(key(countKey(kind), target), count).apply()
        MediaPlaybackOwner.settingsChanged()
    }
    fun motionMode(context: Context, target: WallpaperTarget = WallpaperTarget.HOME) = playbackMode(context, MediaKind.MOTION_PHOTO, target)
    fun setMotionMode(context: Context, mode: MotionMode, target: WallpaperTarget = WallpaperTarget.HOME) = setPlaybackMode(context, MediaKind.MOTION_PHOTO, mode, target)
    fun advanceOnEnd(context: Context, kind: MediaKind, target: WallpaperTarget): Boolean = try {
        kind != MediaKind.IMAGE && context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getBoolean("advance_end_${target.name}_${kind.name}", false)
    } catch (_: ClassCastException) { false }
    fun setAdvanceOnEnd(context: Context, kind: MediaKind, target: WallpaperTarget, enabled: Boolean) {
        if (kind == MediaKind.IMAGE) return
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean("advance_end_${target.name}_${kind.name}", enabled).apply()
        MediaPlaybackOwner.settingsChanged()
    }
}

data class MediaRestartSettings(val enabled: Boolean, val onLock: Boolean, val onUnlock: Boolean) {
    fun withEnabled(value: Boolean) = if (value && !onLock && !onUnlock) copy(enabled = true, onLock = true, onUnlock = true)
        else copy(enabled = value)
}
