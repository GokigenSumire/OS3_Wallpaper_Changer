package dev.abdus.apps.shimmer.p1

import android.webkit.MimeTypeMap
import dev.abdus.apps.shimmer.media.MediaFileTypes
import java.util.Locale

/** 导入时只生成安全后缀；MIME 优先于显示名，避免无后缀的外部文档变成不可播放的 .bin。 */
internal object P1CopyPolicy {
    private val mimeExtensions = mapOf(
        "video/mp4" to "mp4",
        "video/quicktime" to "mov",
        "video/x-matroska" to "mkv",
        "video/webm" to "webm",
        "video/3gpp" to "3gp",
        "video/mp2t" to "ts",
        "image/jpeg" to "jpg",
        "image/png" to "png",
        "image/webp" to "webp",
        "image/gif" to "gif",
        "image/heic" to "heic",
        "image/heif" to "heif",
        "image/avif" to "avif",
    )
    private val safeExtension = Regex("[a-z0-9]{1,8}")

    fun extension(displayName: String, mime: String?): String {
        val normalizedMime = mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        val fromMime = normalizedMime?.let { key ->
            mimeExtensions[key] ?: runCatching { MimeTypeMap.getSingleton().getExtensionFromMimeType(key) }.getOrNull()
        }?.lowercase(Locale.ROOT)?.takeIf { it.matches(safeExtension) }
        if (fromMime != null) return fromMime
        return displayName.substringBefore('?').substringAfterLast('.', "")
            .lowercase(Locale.ROOT)
            .takeIf { it.matches(safeExtension) }
            ?: "bin"
    }

    fun isVideo(displayName: String, mime: String?): Boolean =
        MediaFileTypes.isVideo(displayName, mime)
}
