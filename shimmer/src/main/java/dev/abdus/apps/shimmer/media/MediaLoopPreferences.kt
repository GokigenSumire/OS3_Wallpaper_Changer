package dev.abdus.apps.shimmer.media

import android.content.Context
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p5.TransitionChoice
import dev.abdus.apps.shimmer.p5.TransitionSettings
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object MediaLoopPreferences {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val off = TransitionSettings(choice = TransitionChoice.NONE)
    fun load(context: Context, kind: MediaKind, target: WallpaperTarget): TransitionSettings = runCatching {
        val raw = context.getSharedPreferences("media_loop_${target.name}", Context.MODE_PRIVATE).getString(kind.name, null)
        if (raw == null) off else json.decodeFromString(TransitionSettings.serializer(), raw).normalized()
    }.getOrDefault(off)
    fun save(context: Context, kind: MediaKind, target: WallpaperTarget, value: TransitionSettings) {
        require(kind != MediaKind.IMAGE)
        context.getSharedPreferences("media_loop_${target.name}", Context.MODE_PRIVATE).edit()
            .putString(kind.name, json.encodeToString(value.normalized())).apply()
        MediaPlaybackOwner.settingsChanged()
    }
}
