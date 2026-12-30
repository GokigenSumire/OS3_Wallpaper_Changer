package dev.abdus.apps.shimmer.rear

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.hardware.display.DisplayManager
import android.media.ExifInterface
import android.net.Uri
import android.view.Display
import kotlin.math.roundToInt

/** 背屏逻辑视口；1080 宽渲染画布与宿主 MAML 的 screenWidth 一致。 */
internal data class RearViewport(val width: Int, val height: Int, val renderWidth: Int = 1080) {
    val renderHeight: Int get() = maxOf(1, (renderWidth.toDouble() * height / width).roundToInt())

    init {
        require(width > 0 && height > 0) { "Invalid rear viewport" }
    }

    companion object {
        private const val FALLBACK_WIDTH = 904
        private const val FALLBACK_HEIGHT = 572

        @Suppress("DEPRECATION")
        fun current(context: Context): RearViewport {
            val displays = runCatching {
                context.getSystemService(DisplayManager::class.java)?.displays?.toList().orEmpty()
            }.getOrDefault(emptyList())
            val rear = displays.filter { it.displayId != Display.DEFAULT_DISPLAY && it.width > 0 && it.height > 0 }
                .sortedWith(compareBy<Display> { if (it.displayId == 1) 0 else 1 }.thenBy { it.displayId })
                .firstOrNull()
            return if (rear == null) RearViewport(FALLBACK_WIDTH, FALLBACK_HEIGHT)
            else RearViewport(rear.width, rear.height)
        }
    }
}

internal data class RearImageDimensions(val width: Int, val height: Int)

/** 只读取方向校正后的静态图片尺寸，不把整张图片解码到内存。 */
@SuppressLint("ExifInterface")
internal object RearImageDimensionsReader {
    fun read(context: Context, uri: Uri): RearImageDimensions? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                BitmapFactory.decodeFile(uri.path, options)
            } else {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            }
        }
        val width = options.outWidth
        val height = options.outHeight
        if (width <= 0 || height <= 0) return null
        val rotated = runCatching {
            val orientation = if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                ExifInterface(uri.path!!).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } else {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                } ?: ExifInterface.ORIENTATION_NORMAL
            }
            orientation in setOf(
                ExifInterface.ORIENTATION_ROTATE_90,
                ExifInterface.ORIENTATION_ROTATE_270,
                ExifInterface.ORIENTATION_TRANSPOSE,
                ExifInterface.ORIENTATION_TRANSVERSE,
            )
        }.getOrDefault(false)
        return if (rotated) RearImageDimensions(height, width) else RearImageDimensions(width, height)
    }
}
