package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View

/**
 * 参考图 2528×1600（与 904×572 背屏视口同为 1.58 纵横比）中左侧双摄的归一化位置。
 * 相机参考层只用于编辑预览，严禁传入离线烘焙或宿主包生成路径。
 */
internal data class RearCameraGuideLens(
    val centerXFraction: Float,
    val centerYFraction: Float,
    val radiusFractionOfWidth: Float,
)

internal data class RearCameraGuideCircle(
    val centerX: Float,
    val centerY: Float,
    val radius: Float,
)

internal object RearCameraGuideGeometry {
    /**
     * 上、下两枚摄像头的外壳中心分别位于画面高度的 0.251 与 0.750 处，靠左约 0.153W，
     * 外壳半径约为视口宽度的 0.136W。圆心按宽高分别归一化，半径统一按宽度缩放，
     * 因而在保持背屏纵横比的预览中始终为圆形，并与 GL 视口逐像素对齐。
     */
    val lenses: List<RearCameraGuideLens> = listOf(
        RearCameraGuideLens(centerXFraction = 0.153f, centerYFraction = 0.251f, radiusFractionOfWidth = 0.136f),
        RearCameraGuideLens(centerXFraction = 0.153f, centerYFraction = 0.750f, radiusFractionOfWidth = 0.136f),
    )

    fun circles(width: Float, height: Float): List<RearCameraGuideCircle> {
        if (width <= 0f || height <= 0f) return emptyList()
        return lenses.map { lens ->
            RearCameraGuideCircle(
                centerX = lens.centerXFraction * width,
                centerY = lens.centerYFraction * height,
                radius = lens.radiusFractionOfWidth * width,
            )
        }
    }
}

/**
 * 叠在背屏编辑 GL 预览之上的双摄位置参考。它不消费触摸、不参与图片变换和保存，
 * 仅帮助用户在拖动/缩放/旋转时避开真实背屏的摄像头遮挡区域。
 */
internal class RearCameraGuideView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(42, 5, 8, 14)
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(105, 0, 0, 0)
        strokeWidth = 3.2f * density
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(220, 255, 255, 255)
        strokeWidth = 1.25f * density
    }
    private val innerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(145, 255, 255, 255)
        strokeWidth = 1f * density
    }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(175, 255, 255, 255)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 255, 255, 255)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }

    init {
        tag = TAG
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        contentDescription = null
        setWillNotDraw(false)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (circle in RearCameraGuideGeometry.circles(width.toFloat(), height.toFloat())) {
            canvas.drawCircle(circle.centerX, circle.centerY, circle.radius, fillPaint)
            canvas.drawCircle(circle.centerX, circle.centerY, circle.radius, haloPaint)
            canvas.drawCircle(circle.centerX, circle.centerY, circle.radius, ringPaint)
            canvas.drawCircle(circle.centerX, circle.centerY, circle.radius * INNER_RADIUS_RATIO, innerRingPaint)
            canvas.drawCircle(circle.centerX, circle.centerY, circle.radius * CENTER_DOT_RATIO, centerPaint)
            canvas.drawText(
                CAMERA_LABEL,
                circle.centerX,
                circle.centerY + circle.radius * LABEL_BASELINE_RATIO,
                labelPaint,
            )
        }
    }

    companion object {
        const val TAG = "rear-camera-guide"
        const val CAMERA_LABEL = "摄像头"
        private const val INNER_RADIUS_RATIO = 0.38f
        private const val CENTER_DOT_RATIO = 0.09f
        private const val LABEL_BASELINE_RATIO = 0.82f
    }
}