package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p3.FrameStats
import dev.abdus.apps.shimmer.p3.LiveEditBridge
import dev.abdus.apps.shimmer.p3.P3EditActivity

/**
 * P13 背屏媒体编辑页。继承 P3 的拖动、缩放、旋转、镜像、适配、启用/停用和保存/放弃语义，
 * 支持静态图片、动态照片和视频；动态媒体不显示模糊填充。使用 REAR 独立会话、预览和变换存储。
 */
open class RearEditActivity : P3EditActivity() {
    private val rearStats = FrameStats()
    private var session: RearEditSession? = null
    private var preview: RearEditorPreviewSurface? = null
    private var openProblem: String? = null
    private var tokenValid = false

    override val editorTarget get() = WallpaperTarget.REAR
    override val editorFrameStats get() = rearStats
    override val noEditorMessage get() = openProblem
        ?: "没有可编辑的背屏媒体，请先在播放页应用一张图片、动态照片或视频。"
    override fun editorDiagnosticImageLabel(imageId: String): String = "REAR_IMAGE"

    override fun onCreate(savedInstanceState: Bundle?) {
        // 即使主题被误改为透明，也不让桌面壁纸从背屏编辑页背后漏出。
        window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        window.setBackgroundDrawableResource(android.R.color.black)
        tokenValid = RearGestureConfig.validToken(
            intent.getStringExtra(EXTRA_TOKEN),
            RearGestureConfig.token(this),
        )
        if (!tokenValid) openProblem = "背屏编辑令牌无效，未保存修改。"
        super.onCreate(savedInstanceState)
    }

    override fun acquireEditorSession(): LiveEditBridge.EditSession? {
        if (!tokenValid) return null
        val requestedId = intent.getStringExtra(RearGestureConfig.EXTRA_ITEM_ID)
        return when (val opened = RearEditSession.open(this, requestedId)) {
            is RearEditOpen.Ready -> opened.session.also {
                session = it
                openProblem = null
            }
            is RearEditOpen.Failed -> {
                openProblem = opened.message
                null
            }
        }
    }

    override fun attachEditorPreview(root: FrameLayout) {
        val current = session ?: return
        val created = createRearPreview()
        preview = created
        root.addView(created.view, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        ))
        current.onPreview = { transform, uptime -> created.preview(transform, uptime) }
        current.onImageChanged = { image, uri -> created.show(image, uri, image.original) }
        created.show(current.image, Uri.parse(current.image.imageId), current.image.original)
    }

    protected open fun createRearPreview(): RearEditorPreviewSurface =
        RearEditorPreview(this, RearViewport.current(this), rearStats) { interruptEditor() }

    override fun mapEditorGesturePoint(x: Float, y: Float, out: FloatArray) {
        val current = session ?: return super.mapEditorGesturePoint(x, y, out)
        val rect = Rect()
        if (preview?.viewportRect(rect) != true || rect.width() <= 0 || rect.height() <= 0) {
            return super.mapEditorGesturePoint(x, y, out)
        }
        out[0] = (x - rect.left) / rect.width() * current.image.viewWidth
        out[1] = (y - rect.top) / rect.height() * current.image.viewHeight
    }

    override fun onResume() {
        super.onResume()
        preview?.resumePreview()
    }

    override fun onPause() {
        preview?.pausePreview()
        super.onPause()
    }

    override fun onDestroy() {
        preview?.closePreview()
        preview = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TOKEN = RearGestureConfig.EXTRA_TOKEN

        fun launch(context: Context, itemId: String?) {
            val request = Intent(context, RearEditActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_TOKEN, RearGestureConfig.token(context))
            itemId?.let { request.putExtra(RearGestureConfig.EXTRA_ITEM_ID, it) }
            context.startActivity(request)
        }
    }
}
