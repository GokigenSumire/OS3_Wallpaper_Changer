package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.net.Uri
import android.system.Os
import dev.abdus.apps.shimmer.p3.ImageTransform

/** 以真实文件大小与修改时间为键，文件被覆盖后旧缓存自然失效。 */
internal data class RearContentStamp(
    val sizeBytes: Long,
    val modifiedSeconds: Long,
) {
    companion object {
        fun read(context: Context, uri: Uri): RearContentStamp? = runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                val stat = Os.fstat(afd.fileDescriptor)
                RearContentStamp(stat.st_size, stat.st_mtime)
            }
        }.getOrNull()
    }
}

internal data class RearCachedPlan(val plan: RearVideoPlan?)

/** 有界 LRU：静态图的 null 结果也缓存，避免每次手势都重新探测动态照片/视频元数据。 */
internal class RearPlanCache(private val capacity: Int = 16) {
    private data class Key(val uri: String, val stamp: RearContentStamp)
    private val entries = object : LinkedHashMap<Key, RearCachedPlan>(capacity, 0.75f, true) {}

    @Synchronized
    fun get(uri: String, stamp: RearContentStamp): RearCachedPlan? = entries[Key(uri, stamp)]

    @Synchronized
    fun put(uri: String, stamp: RearContentStamp, plan: RearVideoPlan?) {
        entries[Key(uri, stamp)] = RearCachedPlan(plan)
        while (entries.size > capacity) {
            val eldest = entries.entries.iterator()
            if (eldest.hasNext()) {
                eldest.next()
                eldest.remove()
            }
        }
    }

    @Synchronized
    fun clear() = entries.clear()
}

internal data class RearRenderKey(
    val uri: String,
    val stamp: RearContentStamp,
    val transform: ImageTransform,
    val viewWidth: Int,
    val viewHeight: Int,
    val fillSampling: Int,
)

/** 静态图烘焙结果的小型内存 LRU，命中时复用与宿主槽位摘要一致的 JPEG 字节。 */
internal class RearRenderCache(
    private val maxEntries: Int = 8,
    private val maxBytes: Long = 12L * 1024L * 1024L,
) {
    private val entries = LinkedHashMap<RearRenderKey, RenderedRearImage>()
    private var totalBytes = 0L

    @Synchronized
    fun get(key: RearRenderKey): RenderedRearImage? {
        val value = entries.remove(key) ?: return null
        entries[key] = value
        return value
    }

    @Synchronized
    fun put(key: RearRenderKey, image: RenderedRearImage) {
        entries.remove(key)?.let { totalBytes -= it.jpeg.size.toLong() }
        entries[key] = image
        totalBytes += image.jpeg.size.toLong()
        val iterator = entries.entries.iterator()
        while (iterator.hasNext() && (entries.size > maxEntries || totalBytes > maxBytes)) {
            val eldest = iterator.next()
            totalBytes -= eldest.value.jpeg.size.toLong()
            iterator.remove()
        }
        if (totalBytes < 0L) totalBytes = 0L
    }

    @Synchronized
    fun clear() {
        entries.clear()
        totalBytes = 0L
    }
}

/** 首次目录查询立即进行，随后先快后慢；总等待时间仍不超过约 1.6 秒。 */
internal fun rearCatalogPollDelayMillis(attempt: Int): Long = when {
    attempt <= 0 -> 0L
    attempt <= 12 -> 25L
    attempt <= 17 -> 100L
    else -> 200L
}

internal const val REAR_CATALOG_POLL_ATTEMPTS = 22
