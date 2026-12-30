package dev.abdus.apps.shimmer.ui.playback.components

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import android.widget.ImageView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import dev.abdus.apps.shimmer.media.MediaClip
import dev.abdus.apps.shimmer.media.MediaFileTypes
import dev.abdus.apps.shimmer.media.MediaFrameState
import dev.abdus.apps.shimmer.media.MediaKind
import dev.abdus.apps.shimmer.media.MediaPlaybackOwner
import dev.abdus.apps.shimmer.media.MediaProbe
import dev.abdus.apps.shimmer.ui.effects.BackdropBlurTransformation
import dev.abdus.apps.shimmer.ui.effects.GlassEffectDefaults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val PreviewSizePx = 720

private sealed interface MovingPreview {
    data class Video(val clip: MediaClip) : MovingPreview
    data class Animation(val image: AnimatedImageDrawable) : MovingPreview
}

private fun movingPreview(context: Context, id: String, name: String): MovingPreview? {
    val uri = Uri.parse(id)
    if (uri.scheme !in setOf("content", "file", "android.resource")) return null
    val resolver = context.contentResolver
    val mime = runCatching { resolver.getType(uri) }.getOrNull()
    if (MediaFileTypes.isVideo(name, mime) || MediaFileTypes.isVideo(uri.path.orEmpty())) {
        return MovingPreview.Video(MediaClip(id, MediaKind.VIDEO))
    }
    MediaProbe.motionPhoto(resolver, uri)?.let { motion ->
        return MovingPreview.Video(MediaClip(id, MediaKind.MOTION_PHOTO, range = motion.video))
    }
    return runCatching {
        val drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            // A static image already has a downsampled Coil request. Only decode animated formats here.
            require(info.isAnimated)
            val (width, height) = info.size.run { width to height }
            val scale = minOf(1f, PreviewSizePx.toFloat() / maxOf(width, height))
            decoder.setTargetSize((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
        } as? AnimatedImageDrawable
        drawable?.let { MovingPreview.Animation(it) }
    }.getOrNull()
}

@Composable
internal fun QueueMediaPreview(id: String, name: String, description: String, active: Boolean) = key(id, name) {
    val context = LocalContext.current
    val moving by produceState<MovingPreview?>(null, context, id, name) {
        value = withContext(Dispatchers.IO) { movingPreview(context, id, name) }
    }
    val backdrop = remember(context) {
        ImageRequest.Builder(context).data(id).size(GlassEffectDefaults.BackdropDecodeSizePx)
            .precision(Precision.INEXACT).allowHardware(false)
            .transformations(BackdropBlurTransformation()).diskCachePolicy(CachePolicy.DISABLED).build()
    }
    val poster = remember(context) {
        ImageRequest.Builder(context).data(id).size(PreviewSizePx).precision(Precision.INEXACT)
            .diskCachePolicy(CachePolicy.DISABLED).build()
    }
    var posterFailed by remember { mutableStateOf(false) }
    var videoVisible by remember(moving, active) { mutableStateOf(false) }
    val visibleMedia = moving.takeIf { active }
    val showPoster = !videoVisible && visibleMedia !is MovingPreview.Animation
    Box(Modifier.fillMaxSize().semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        AsyncImage(backdrop, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        when (visibleMedia) {
            is MovingPreview.Video -> AndroidView(
                factory = { QueueVideoView(it, visibleMedia.clip) { videoVisible = it } },
                modifier = Modifier.fillMaxSize(),
                onRelease = QueueVideoView::release,
            )
            is MovingPreview.Animation -> AndroidView(
                factory = { ImageView(it).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setImageDrawable(visibleMedia.image)
                    visibleMedia.image.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                    visibleMedia.image.start()
                } },
                modifier = Modifier.fillMaxSize(),
                onRelease = { view -> visibleMedia.image.stop(); view.setImageDrawable(null) },
            )
            null -> Unit
        }
        AsyncImage(poster, contentDescription = null, modifier = Modifier.fillMaxSize().alpha(if (showPoster) 1f else 0f),
            contentScale = ContentScale.Fit, onError = { posterFailed = true }, onSuccess = { posterFailed = false })
        if (showPoster && posterFailed) {
            Text("无法读取预览", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A texture participates in card clipping, scrolling and the tab animation. */
private class QueueVideoView(context: Context, private val clip: MediaClip, private val onFrame: (Boolean) -> Unit) :
    TextureView(context), TextureView.SurfaceTextureListener {
    private var session: MediaPlaybackOwner.Session? = null
    private var surface: Surface? = null
    private val owner = MediaPlaybackOwner(context, ::updateFrame, queuePreview = true)
    private var fittedAspect = 0f
    private var frameVisible = false

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        val output = Surface(texture)
        surface = output
        session = owner.open(clip, output)
        updateFrame()
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        fittedAspect = 0f
        updateFrame()
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        session?.frameConsumed()
        updateFrame()
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        release()
        return true
    }

    fun release() {
        val current = session
        val output = surface
        session = null
        surface = null
        if (current != null) current.close { output?.release() } else output?.release()
        updateFrame()
    }

    private fun updateFrame() {
        val active = session
        val aspect = active?.videoAspect ?: 0f
        if (aspect > 0f && aspect.isFinite() && aspect != fittedAspect && width > 0 && height > 0) {
            val frameAspect = width.toFloat() / height
            setTransform(Matrix().apply {
                setScale(minOf(1f, aspect / frameAspect), minOf(1f, frameAspect / aspect), width / 2f, height / 2f)
            })
            fittedAspect = aspect
        }
        val showing = active?.state == MediaFrameState.VIDEO || active?.resumeFrameHeld == true
        if (showing != frameVisible) {
            frameVisible = showing
            onFrame(showing)
        }
    }
}
