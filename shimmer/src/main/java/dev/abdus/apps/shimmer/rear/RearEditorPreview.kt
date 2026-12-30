package dev.abdus.apps.shimmer.rear

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.opengl.GLSurfaceView
import android.view.View
import android.widget.FrameLayout
import dev.abdus.apps.shimmer.ImageLoader
import dev.abdus.apps.shimmer.ImageSet
import dev.abdus.apps.shimmer.ShimmerRenderer
import dev.abdus.apps.shimmer.media.MediaPreferences
import dev.abdus.apps.shimmer.media.MotionMode
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p10.editor.LockPreviewResources
import dev.abdus.apps.shimmer.p3.FrameStats
import dev.abdus.apps.shimmer.p3.ImageTransform
import dev.abdus.apps.shimmer.p3.LiveEditBridge
import dev.abdus.apps.shimmer.p5.TransitionSpec
import dev.abdus.apps.shimmer.recycleAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

interface RearEditorPreviewSurface {
    val view: View
    fun show(nextImage: LiveEditBridge.EditImage, nextUri: Uri, transform: ImageTransform)
    fun preview(transform: ImageTransform, inputUptimeMillis: Long)
    fun resumePreview()
    fun pausePreview()
    fun closePreview()
    fun viewportRect(out: Rect): Boolean
}

/**
 * 背屏媒体（静态图、动态照片或视频）的独立私有预览。GL 画面按背屏纵横比居中，
 * 不读取正式 HOME/LOCK Engine，不自动复制，不与正式渲染器共享纹理或 Bitmap。
 * 动态照片与视频走真实播放控制面，编辑时按背屏播放模式播放而非只显示封面。
 */
/** 动态媒体在非静态播放模式下使用源视频的有向尺寸，使编辑预览与宿主实时视频构图一致。 */
internal fun rearEditorLogicalImageSet(image: ImageSet, playbackMode: MotionMode): ImageSet {
    val clip = image.mediaClip ?: return image
    if (playbackMode == MotionMode.STILL) return image
    val width = clip.videoWidth
    val height = clip.videoHeight
    if (width <= 0 || height <= 0) return image
    if (image.width == width && image.height == height &&
        image.sourceWidth == width && image.sourceHeight == height) return image
    return image.copy(
        width = width,
        height = height,
        sourceWidth = width,
        sourceHeight = height,
    )
}

@SuppressLint("ViewConstructor")
internal class RearEditorPreview(
    context: Context,
    private val viewport: RearViewport,
    private val stats: FrameStats = FrameStats(),
    private val onUnavailable: () -> Unit,
) : FrameLayout(context), RearEditorPreviewSurface {
    override val view: View get() = this
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val appContext = context.applicationContext
    private val loader = ImageLoader(context.contentResolver, context.resources)
    private val surface = GLSurfaceView(context).apply { tag = SURFACE_TAG }
    private val cameraGuide = RearCameraGuideView(context)
    private val pixels = LockPreviewResources<ImageSet>(ImageSet::recycleAll)
    private var decode: Job? = null
    private var refine: Job? = null
    private var uri: Uri? = null
    private var image: LiveEditBridge.EditImage? = null
    @Volatile private var generation = 0L
    @Volatile private var closed = false
    @Volatile private var paused = false
    @Volatile private var ready = false
    @Volatile private var placement = ImageTransform()

    private val renderer: ShimmerRenderer = ShimmerRenderer(object : ShimmerRenderer.Callbacks {
        override fun requestRender() {
            if (!closed && !paused) surface.requestRender()
        }

        override fun onRendererReady() {
            loader.maxTextureSize = renderer.maxTextureSize
            ready = true
            post { if (!closed && !paused) requestDecode() }
        }

        override fun onReadyForNextImage() = Unit
        override fun onSurfaceDimensionsChanged(width: Int, height: Int) {
            loader.setViewportSize(width, height)
        }
    }, mediaContext = appContext, wallpaperTarget = WallpaperTarget.REAR)

    init {
        setBackgroundColor(Color.rgb(16, 18, 23))
        isClickable = false
        surface.apply {
            setEGLContextClientVersion(3)
            setEGLConfigChooser(8, 8, 8, 0, 0, 0)
            preserveEGLContextOnPause = false
            setRenderer(object : GLSurfaceView.Renderer {
                override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
                    if (closed) return
                    renderer.frameStats = stats
                    renderer.setEffectTransitionDuration(0)
                    renderer.onSurfaceCreated()
                }

                override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
                    if (!closed && ready) renderer.onSurfaceChanged(width, height)
                }

                override fun onDrawFrame(gl: GL10?) {
                    if (!closed && ready) renderer.onDrawFrame()
                }
            })
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        }
        loader.setViewportSize(viewport.renderWidth, viewport.renderHeight)
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // 参考层只跟随居中后的 GL 视口，位于图片之上、全屏手势层之下，不参与烘焙。
        addView(cameraGuide, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun show(nextImage: LiveEditBridge.EditImage, nextUri: Uri, transform: ImageTransform) {
        if (closed) return
        image = nextImage
        uri = nextUri
        placement = transform.sanitized()
        generation++
        decode?.cancel()
        refine?.cancel()
        requestDecode()
    }

    override fun preview(transform: ImageTransform, inputUptimeMillis: Long) {
        if (closed || paused) return
        placement = transform.sanitized()
        val current = image ?: return
        renderer.setLiveTransform(current.imageId, placement, inputUptimeMillis)
        val clip = pixels.current()?.mediaClip
        if (clip != null &&
            MediaPreferences.playbackMode(appContext, clip.kind, WallpaperTarget.REAR) != MotionMode.STILL) {
            // 播放器纹理本身是源分辨率帧，拖动/缩放时重载封面会重启解码并造成跳帧。
            refine?.cancel()
            refine = null
            return
        }
        refine?.cancel()
        refine = scope.launch {
            delay(180L)
            requestDecode(onlyRefine = true)
        }
    }

    override fun viewportRect(out: Rect): Boolean {
        if (closed || !surface.isShown) return false
        return surface.getGlobalVisibleRect(out) && out.width() > 0 && out.height() > 0
    }

    private fun requestDecode(onlyRefine: Boolean = false) {
        if (!ready || paused || closed) return
        val current = image ?: return
        val currentUri = uri ?: return
        if (onlyRefine) {
            val decoded = pixels.current() ?: return
            if (decoded.id != current.imageId || !loader.needsFinerDecode(decoded, placement)) return
        }
        val ticket = ++generation
        decode?.cancel()
        decode = scope.launch {
            var loaded: ImageSet? = null
            try {
                withContext(Dispatchers.Default) {
                    val decoded = loader.loadFromUri(currentUri, blurAmount = 0f, transform = placement)
                    loaded = decoded?.let { image ->
                        val clip = image.mediaClip
                        if (clip == null) image else {
                            val mode = MediaPreferences.playbackMode(appContext, clip.kind, WallpaperTarget.REAR)
                            rearEditorLogicalImageSet(image, mode)
                        }
                    }
                }
                if (closed || paused || generation != ticket) return@launch
                val decoded = loaded ?: run {
                    onUnavailable()
                    return@launch
                }
                val uploadTicket = pixels.enqueue(decoded) ?: run {
                    loaded = null
                    return@launch
                }
                loaded = null
                surface.queueEvent {
                    val upload = pixels.take(uploadTicket) ?: return@queueEvent
                    if (closed || paused || !ready || generation != ticket) {
                        upload.recycleAll()
                    } else {
                        val next = upload.copy(id = current.imageId)
                        try {
                            renderer.setImage(next, placement, TransitionSpec.NONE)
                            pixels.uploaded(next)
                            surface.requestRender()
                        } catch (_: RuntimeException) {
                            ready = false
                            next.recycleAll()
                            post { if (!closed) onUnavailable() }
                        }
                    }
                }
            } finally {
                loaded?.recycleAll()
            }
        }
    }

    override fun resumePreview() {
        renderer.setMediaPlaybackAllowed(true)
        if (closed || !paused) {
            if (!closed) surface.requestRender()
            return
        }
        paused = false
        surface.onResume()
        requestDecode()
    }

    override fun pausePreview() {
        renderer.setMediaPlaybackAllowed(false)
        if (closed || paused) return
        paused = true
        generation++
        decode?.cancel()
        decode = null
        refine?.cancel()
        refine = null
        surface.onPause()
        ready = false
        renderer.onContextLost()
        pixels.clearAfterRendererStopped()
    }

    override fun closePreview() {
        renderer.setMediaPlaybackAllowed(false)
        if (closed) return
        pausePreview()
        closed = true
        pixels.closeAfterRendererStopped()
        uri = null
        image = null
        scope.cancel()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val availableWidth = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val availableHeight = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        val aspect = viewport.width.toFloat() / viewport.height.toFloat()
        val childWidth: Int
        val childHeight: Int
        if (availableWidth.toFloat() / availableHeight.toFloat() > aspect) {
            childHeight = availableHeight
            childWidth = (availableHeight * aspect).roundToInt().coerceAtLeast(1)
        } else {
            childWidth = availableWidth
            childHeight = (availableWidth / aspect).roundToInt().coerceAtLeast(1)
        }
        val childWidthSpec = MeasureSpec.makeMeasureSpec(childWidth, MeasureSpec.EXACTLY)
        val childHeightSpec = MeasureSpec.makeMeasureSpec(childHeight, MeasureSpec.EXACTLY)
        surface.measure(childWidthSpec, childHeightSpec)
        cameraGuide.measure(childWidthSpec, childHeightSpec)
        setMeasuredDimension(availableWidth, availableHeight)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val height = bottom - top
        val childWidth = surface.measuredWidth
        val childHeight = surface.measuredHeight
        val childLeft = (width - childWidth) / 2
        val childTop = (height - childHeight) / 2
        surface.layout(childLeft, childTop, childLeft + childWidth, childTop + childHeight)
        cameraGuide.layout(childLeft, childTop, childLeft + childWidth, childTop + childHeight)
    }

    companion object {
        const val SURFACE_TAG = "rear-preview-surface"
    }
}
