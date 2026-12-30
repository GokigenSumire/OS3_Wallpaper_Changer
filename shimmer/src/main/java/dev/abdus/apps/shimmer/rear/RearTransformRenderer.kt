package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import dev.abdus.apps.shimmer.p3.BackgroundBlur
import dev.abdus.apps.shimmer.p3.FitMode
import dev.abdus.apps.shimmer.p3.ImageTransform
import dev.abdus.apps.shimmer.p3.P3Defaults
import dev.abdus.apps.shimmer.p3.SmartFit
import dev.abdus.apps.shimmer.p3.TransformMath
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.PI
import kotlin.math.sin

internal data class RenderedRearImage(val jpeg: ByteArray, val width: Int, val height: Int)

/**
 * 把 P3 的 ImageTransform 精确烘焙成背屏静态 JPEG。背景、镜像、旋转、缩放与平移的顺序
 * 与 TransformMath/ShimmerRenderer 一致；不包含自动复制或实时特效。
 */
internal object RearTransformRenderer {
    private const val JPEG_QUALITY = 92
    private val background = Color.rgb(16, 18, 23)

    fun renderJpeg(
        context: Context,
        uri: Uri,
        transform: ImageTransform,
        viewport: RearViewport,
        fillSampling: Int = 0,
    ): RenderedRearImage {
        val source = RearPackage.decode(context, uri)
        return try {
            val output = render(source, transform.sanitized(), viewport, fillSampling)
            try {
                RenderedRearImage(RearPackage.encodeBitmap(output), output.width, output.height)
            } finally {
                output.recycle()
            }
        } finally {
            if (!source.isRecycled) source.recycle()
        }
    }

    fun render(source: Bitmap, transform: ImageTransform, viewport: RearViewport, fillSampling: Int = 0): Bitmap {
        require(source.width > 0 && source.height > 0) { "Empty rear source image" }
        val viewWidth = viewport.renderWidth
        val viewHeight = viewport.renderHeight
        val output = Bitmap.createBitmap(viewWidth, viewHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(background)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val safe = transform.sanitized()
        if (safe.blurFill && !TransformMath.coversViewport(safe, source.width, source.height, viewWidth, viewHeight)) {
            val fill = blurred(source)
            if (fill != null) {
                try {
                    drawFill(canvas, fill, safe, viewWidth, viewHeight, fillSampling, paint)
                } finally {
                    fill.recycle()
                }
            }
        }
        canvas.drawBitmap(source, placementMatrix(safe, source.width, source.height, viewWidth, viewHeight), paint)
        return output
    }

    private fun drawFill(
        canvas: Canvas,
        fill: Bitmap,
        safe: ImageTransform,
        viewWidth: Int,
        viewHeight: Int,
        sampling: Int,
        paint: Paint,
    ) {
        val w = viewWidth.toFloat()
        val h = viewHeight.toFloat()
        when (sampling.coerceIn(0, 2)) {
            2 -> canvas.drawBitmap(fill, null, RectF(0f, 0f, w, h), paint)
            1 -> {
                val rows = 24
                val vertices = FloatArray((rows + 1) * 4)
                for (row in 0..rows) {
                    val y = h * rearSplitFillRow(row.toFloat() / rows)
                    val index = row * 4
                    vertices[index + 1] = y
                    vertices[index + 2] = w
                    vertices[index + 3] = y
                }
                canvas.drawBitmapMesh(fill, 1, rows, vertices, 0, null, 0, paint)
            }
            else -> canvas.drawBitmap(
                fill,
                placementMatrix(TransformMath.backgroundTransform(safe), fill.width, fill.height, viewWidth, viewHeight),
                paint,
            )
        }
    }

    /** Android Canvas y 向下；与 TransformMath 的“局部镜像→绕中心旋转→缩放→平移”顺序一致。 */
    internal fun placementMatrix(transform: ImageTransform, imageWidth: Int, imageHeight: Int, viewWidth: Int, viewHeight: Int): Matrix {
        val scale = TransformMath.totalScale(transform, imageWidth, imageHeight, viewWidth, viewHeight)
        val matrix = Matrix()
        matrix.setTranslate(-imageWidth / 2f, -imageHeight / 2f)
        matrix.postScale(
            if (transform.mirrorHorizontal) -scale else scale,
            if (transform.mirrorVertical) -scale else scale,
        )
        matrix.postRotate(transform.rotationDegrees)
        matrix.postTranslate(
            viewWidth / 2f + transform.offsetX * viewWidth,
            viewHeight / 2f + transform.offsetY * viewHeight,
        )
        return matrix
    }

    private fun blurred(source: Bitmap): Bitmap? = runCatching {
        val (targetWidth, targetHeight) = BackgroundBlur.targetSize(source.width, source.height)
        var current = source
        val scaled: Bitmap
        if (max(source.width, source.height) >= 2 * max(targetWidth, targetHeight)) {
            scaled = Bitmap.createScaledBitmap(source, max(1, source.width / 2), max(1, source.height / 2), true)
            current = scaled
        } else {
            scaled = source
        }
        val sized = if (current.width == targetWidth && current.height == targetHeight) current
        else Bitmap.createScaledBitmap(current, targetWidth, targetHeight, true)
        try {
            val pixels = IntArray(targetWidth * targetHeight)
            sized.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
            BackgroundBlur.blurAndDim(pixels, targetWidth, targetHeight)
            Bitmap.createBitmap(pixels, targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        } finally {
            if (sized !== current && sized !== source && !sized.isRecycled) sized.recycle()
            if (current !== source && !current.isRecycled) current.recycle()
        }
    }.getOrNull()
}

/** The split fill meets at the source's center and gradually increases the space for its edges. */
internal fun rearSplitFillRow(sourceRow: Float): Float =
    sourceRow + (0.5 * sin(2 * PI * sourceRow) / (2 * PI)).toFloat()

/** Host MAML only has complete (1) and cover (2); map each P3 moving fit policy deterministically. */
internal fun rearMovingFitUsesContain(
    defaults: P3Defaults,
    imageWidth: Int,
    imageHeight: Int,
    viewWidth: Int,
    viewHeight: Int,
): Boolean {
    if (imageWidth <= 0 || imageHeight <= 0 || viewWidth <= 0 || viewHeight <= 0) return true
    val mode = if (defaults.smartFit) {
        SmartFit.choose(imageWidth, imageHeight, viewWidth, viewHeight)
    } else {
        defaults.fitMode
    }
    val imageRatio = imageWidth.toFloat() / imageHeight.toFloat()
    val viewRatio = viewWidth.toFloat() / viewHeight.toFloat()
    return when (mode) {
        FitMode.CONTAIN -> true
        FitMode.COVER -> false
        FitMode.FIT_WIDTH -> imageRatio >= viewRatio
        FitMode.FIT_HEIGHT -> imageRatio <= viewRatio
    }
}
