package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.provider.OpenableColumns
import dev.abdus.apps.shimmer.media.MediaByteRange
import dev.abdus.apps.shimmer.media.MediaKind
import dev.abdus.apps.shimmer.media.MediaPreferences
import dev.abdus.apps.shimmer.media.MotionMode
import dev.abdus.apps.shimmer.media.MediaFileTypes
import dev.abdus.apps.shimmer.media.MediaProbe
import dev.abdus.apps.shimmer.media.MediaSourceBounds
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p3.FitMode
import dev.abdus.apps.shimmer.p3.ImageTransform
import dev.abdus.apps.shimmer.p3.TransformMath
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.min
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal enum class RearMediaKind { STILL, VIDEO }

internal fun rearMediaKind(uri: String, mime: String?): RearMediaKind =
    if (MediaFileTypes.isVideo(uri, mime)) RearMediaKind.VIDEO else RearMediaKind.STILL

internal data class RearVideoInfo(
    val width: Int,
    val height: Int,
    val rotation: Int,
    val durationMs: Long?,
    val sizeBytes: Long,
)

/** 视频文件的读取范围。动态照片只把内嵌 MP4 的范围送入提取器和 muxer。 */
internal data class RearVideoPlan(
    val info: RearVideoInfo,
    val range: MediaByteRange? = null,
    val motionPhoto: Boolean = false,
)

internal data class RearSlice(val offset: Long, val length: Long)

/**
 * 宿主 Video 视图几何。宿主 MAML 的 scaleMode=1 是 FIT_XY（会拉伸），2 是 FIT_CROP（等比铺满并裁剪），
 * 3 是 FIT_START；这里把 Video 视图本身设为视频等比 contain 大小并使用 scaleMode=2，使其只按视频纵横比
 * 铺满该视图，再由 View 的缩放、镜像、旋转与平移表达 P3 变换，避免宿主把视频拉伸变形。
 */
internal data class RearVideoHostTransform(
    val widthPixels: Float,
    val heightPixels: Float,
    val centerX: Float,
    val centerY: Float,
    val scaleX: Float,
    val scaleY: Float,
    val rotationDegrees: Float,
    val xPixels: Float,
    val yPixels: Float,
)

internal const val HOST_VIDEO_SCALE_FIT_CROP = 2

internal fun rearVideoHostTransform(
    transform: ImageTransform,
    info: RearVideoInfo,
    viewport: RearViewport,
): RearVideoHostTransform? {
    val viewWidth = viewport.renderWidth
    val viewHeight = viewport.renderHeight
    if (info.width <= 0 || info.height <= 0 || viewWidth <= 0 || viewHeight <= 0) return null
    val contain = min(viewWidth.toDouble() / info.width, viewHeight.toDouble() / info.height)
    if (!contain.isFinite() || contain <= 0.0) return null
    val safe = transform.sanitized()
    val baseWidth = info.width * contain
    val baseHeight = info.height * contain
    if (!baseWidth.isFinite() || !baseHeight.isFinite() || baseWidth <= 0.0 || baseHeight <= 0.0) return null
    val desired = TransformMath.totalScale(
        safe, info.width, info.height, viewWidth, viewHeight,
    ).toDouble()
    val scale = (desired / contain).takeIf { it.isFinite() && it > 0.0 }
        ?.coerceIn(0.001, 100.0) ?: 1.0
    val sx = (if (safe.mirrorHorizontal) -scale else scale).toFloat()
    val sy = (if (safe.mirrorVertical) -scale else scale).toFloat()
    return RearVideoHostTransform(
        widthPixels = baseWidth.toFloat(),
        heightPixels = baseHeight.toFloat(),
        centerX = (baseWidth / 2.0).toFloat(),
        centerY = (baseHeight / 2.0).toFloat(),
        scaleX = sx,
        scaleY = sy,
        rotationDegrees = safe.rotationDegrees,
        xPixels = ((viewWidth - baseWidth) / 2.0 + safe.offsetX * viewWidth).toFloat(),
        yPixels = ((viewHeight - baseHeight) / 2.0 + safe.offsetY * viewHeight).toFloat(),
    )
}

/**
 * 主应用侧的视频包封装。宿主 MAML 支持 [Video] 与 VideoCommand；这里仅保留视频轨并丢弃音频，
 * 将视频和预览图一起封装为宿主可接收的 .mrc 文件。实际视频解码由宿主完成。
 */
internal object RearVideoPackage {
    const val MAX_PACKAGE_BYTES = 180L * 1024L * 1024L
    private const val H264_MIME = "video/avc"
    private const val HEVC_MIME = "video/hevc"
    private const val H265_MIME = "video/h265"
    private val SUPPORTED_VIDEO_MIMES = setOf(H264_MIME, HEVC_MIME, H265_MIME)
    private const val MAX_VIDEO_BYTES = MAX_PACKAGE_BYTES - 1024L * 1024L
    private const val MAX_MUX_INPUT_BYTES = 16 * 1024 * 1024
    private const val VIDEO_ENTRY = "assets/video.mp4"
    private const val PREVIEW_ENTRY = "preview.jpg"

    fun supportsVideoCodec(mime: String?): Boolean = mime in SUPPORTED_VIDEO_MIMES

    /** MediaExtractor 与 MediaCodec 的标志位并不相同，muxer 只接收 MediaCodec.BufferInfo 的合法标志。 */
    internal fun muxerFlags(sampleFlags: Int): Int {
        if (sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED != 0) {
            throw RearProblem("背屏视频暂不支持加密视频")
        }
        if (sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME != 0) {
            throw RearProblem("背屏视频格式不兼容，请尝试其他 H.264/HEVC MP4 视频")
        }
        return if (sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
            MediaCodec.BUFFER_FLAG_KEY_FRAME
        } else 0
    }

    /**
     * 把 AFD 起点和可选字节范围合成为系统媒体类可用的切片。
     * 返回空切片长度为 -1 时表示只能从文件起点交给系统读取；非零起点不能安全降级。
     */
    internal fun locateSlice(assetStart: Long, total: Long, range: MediaByteRange?): RearSlice? {
        if (assetStart < 0) return null
        if (range == null) {
            if (total > 0) return RearSlice(assetStart, total)
            return if (assetStart == 0L) RearSlice(0, -1) else null
        }
        if (total < 0 || !range.fits(total)) return null
        val offset = runCatching { Math.addExact(assetStart, range.offset) }.getOrNull() ?: return null
        return RearSlice(offset, range.length)
    }

    fun probe(context: Context, uri: Uri, range: MediaByteRange? = null): RearVideoInfo? {
        val afd = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r") }.getOrNull()
        val retriever = MediaMetadataRetriever()
        return try {
            var recordedSize = -1L
            if (afd != null) {
                val total = MediaSourceBounds.length(
                    afd.declaredLength,
                    afd.parcelFileDescriptor.statSize,
                    afd.startOffset,
                )
                val slice = locateSlice(afd.startOffset, total, range) ?: return null
                val stat = afd.parcelFileDescriptor.statSize
                if (stat >= 0 && slice.offset > stat) return null
                if (slice.length > 0) retriever.setDataSource(afd.fileDescriptor, slice.offset, slice.length)
                else if (slice.offset == 0L) retriever.setDataSource(afd.fileDescriptor)
                else return null
                recordedSize = range?.length ?: slice.length.takeIf { it > 0 } ?: -1L
            } else {
                if (range != null) return null
                retriever.setDataSource(context, uri)
            }
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull()?.takeIf { it > 0 } ?: return null
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull()?.takeIf { it > 0 } ?: return null
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val swap = Math.floorMod(rotation, 180) == 90
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.takeIf { it >= 0 }
            RearVideoInfo(
                width = if (swap) height else width,
                height = if (swap) width else height,
                rotation = rotation,
                durationMs = duration,
                sizeBytes = recordedSize,
            )
        } catch (_: Exception) {
            null
        } finally {
            retriever.release()
            runCatching { afd?.close() }
        }
    }

    private val IMAGE_CONTAINER_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "avif")

    private fun displayName(context: Context, uri: Uri): String {
        val queried = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        return queried ?: uri.lastPathSegment.orEmpty()
    }

    private fun likelyImageContainer(context: Context, uri: Uri, mime: String?): Boolean {
        if (mime?.startsWith("image/", ignoreCase = true) == true) return true
        val extension = displayName(context, uri).substringBefore('?').substringAfterLast('.', "").lowercase()
        return extension in IMAGE_CONTAINER_EXTENSIONS
    }

    /** 普通视频读取整段视频轨；动态照片优先读取安全元数据声明的内嵌 MP4 字节范围。 */
    fun plan(context: Context, uri: Uri): RearVideoPlan? {
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val imageLike = likelyImageContainer(context, uri, mime)
        // 部分提供者会把动态照片 MIME 误报为 video/*，图片容器应先做安全的动态照片解析。
        val motion = if (imageLike) MediaProbe.motionPhoto(context.contentResolver, uri) else null
        if (motion != null) {
            return probe(context, uri, motion.video)?.let {
                RearVideoPlan(it, motion.video, motionPhoto = true)
            }
        }
        if (rearMediaKind(uri.toString(), mime) == RearMediaKind.VIDEO) {
            val full = probe(context, uri)
            if (full != null) return RearVideoPlan(full)
            if (!imageLike) {
                val fallback = MediaProbe.motionPhoto(context.contentResolver, uri)
                if (fallback != null) return probe(context, uri, fallback.video)?.let {
                    RearVideoPlan(it, fallback.video, motionPhoto = true)
                }
            }
            return null
        }
        if (!imageLike) {
            val late = MediaProbe.motionPhoto(context.contentResolver, uri) ?: return null
            return probe(context, uri, late.video)?.let {
                RearVideoPlan(it, late.video, motionPhoto = true)
            }
        }
        return null
    }

    /** 选择模式与循环写包保持同一判断，避免身份缓存复用旧 loop 的宿主包。 */
    fun shouldLoop(context: Context, plan: RearVideoPlan): Boolean {
        val mode = if (plan.motionPhoto) {
            MediaPreferences.motionMode(context, WallpaperTarget.REAR)
        } else {
            MediaPreferences.playbackMode(context, MediaKind.VIDEO, WallpaperTarget.REAR)
        }
        return mode == MotionMode.LOOP
    }

    fun identity(
        uri: String,
        info: RearVideoInfo,
        fit: Boolean,
        range: MediaByteRange? = null,
        motionPhoto: Boolean = false,
        gesture: RearGestureMarker? = null,
        loop: Boolean = true,
        transform: ImageTransform? = null,
    ): String {
        val material = buildString {
            append(if (motionPhoto) "rear-motion-v2|" else "rear-video-v2|")
            append(uri)
            append('|').append(range?.offset ?: -1L)
            append('|').append(range?.length ?: -1L)
            append('|').append(info.width).append('x').append(info.height)
            append('|').append(info.rotation)
            append('|').append(info.durationMs ?: -1L)
            append('|').append(info.sizeBytes)
            append('|').append(if (fit) "fit" else "fill")
            append('|').append(if (loop) "loop" else "once")
            gesture?.let { append('|').append(it.digestMaterial()) }
            transform?.sanitized()?.let {
                append("|transform=").append(it.fitMode.name)
                append(':').append(it.userScale)
                append(':').append(it.offsetX)
                append(':').append(it.offsetY)
                append(':').append(it.rotationDegrees)
                append(':').append(if (it.mirrorHorizontal) 1 else 0)
                append(':').append(if (it.mirrorVertical) 1 else 0)
            }
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(Charsets.UTF_8))
            .take(12)
            .joinToString("") { "%02x".format(it) } + if (fit) "f" else "c"
    }

    fun identity(
        uri: String,
        plan: RearVideoPlan,
        fit: Boolean,
        gesture: RearGestureMarker? = null,
        loop: Boolean = true,
        transform: ImageTransform? = null,
    ): String = identity(uri, plan.info, fit, plan.range, plan.motionPhoto, gesture, loop, transform)

    fun manifest(
        fit: Boolean,
        gesture: RearGestureMarker? = null,
        loop: Boolean = true,
        transform: ImageTransform? = null,
        info: RearVideoInfo? = null,
        viewport: RearViewport? = null,
    ): String {
        // 宿主 MAML Video：1=拉伸至视图，2=等比铺满视图（FIT_CROP），3=按比例测量（FIT_START）。
        // 这里始终使用 2，并让视图尺寸等于视频的 contain 框；视图与视频同比例时不会裁剪或拉伸。
        val hostTransform = when {
            transform != null && info != null && viewport != null ->
                rearVideoHostTransform(transform, info, viewport)
            transform == null && fit && info != null && viewport != null ->
                rearVideoHostTransform(ImageTransform(fitMode = FitMode.CONTAIN), info, viewport)
            else -> null
        }
        val scaleMode = HOST_VIDEO_SCALE_FIT_CROP
        // 默认无限循环 loop="1"；动态照片/视频选择单次模式时写入 loop="0"。
        val loopValue = if (loop) 1 else 0
        val markers = gesture?.let {
            it.xmlVars() + "\n              " + it.xmlButton(width = "#view_width", height = "#view_height")
        }.orEmpty()
        val videoWidth = hostTransform?.let { number(it.widthPixels) } ?: "#view_width"
        val videoHeight = hostTransform?.let { number(it.heightPixels) } ?: "#view_height"
        val geometry = hostTransform?.let {
            """ x="${number(it.xPixels)}" y="${number(it.yPixels)}" scaleX="${number(it.scaleX)}" scaleY="${number(it.scaleY)}" rotation="${number(it.rotationDegrees)}" centerX="${number(it.centerX)}" centerY="${number(it.centerY)}" scaleMode="$scaleMode""""
        } ?: """ scaleMode="$scaleMode""""
        return """
            <Widget frameRate="0" scaleByDensity="false" screenWidth="1080" version="2">
              <Var name="os3RearVideoAod" type="number" expression="1" const="true"/>
              <Var name="isAod" type="number" expression="0" const="true"/>
              <Var name="aod_state" type="number" expression="0" const="true"/>
              <Function name="playVideo">
                <VideoCommand target="bgVideo" command="play"/>
              </Function>
              <Function name="pauseVideo">
                <VideoCommand target="bgVideo" command="pause"/>
              </Function>
              <Video w="$videoWidth" h="$videoHeight" name="bgVideo" layerType="bottom"$geometry/>
              $markers
              <ExternalCommands>
                <Trigger action="init">
                  <FrameRateCommand rate="30"/>
                  <VideoCommand target="bgVideo" command="config" path="'$VIDEO_ENTRY'" loop="$loopValue" scaleMode="$scaleMode"/>
                  <FunctionCommand target="playVideo" delay="1"/>
                </Trigger>
                <Trigger action="resume">
                  <FrameRateCommand rate="30"/>
                  <FunctionCommand target="playVideo"/>
                </Trigger>
                <Trigger action="pause">
                  <IfCommand ifCondition="(#isAod == 0)">
                    <Consequent>
                      <FunctionCommand target="pauseVideo"/>
                    </Consequent>
                  </IfCommand>
                </Trigger>
                <Trigger action="enterAod">
                  <VariableCommand name="isAod" expression="1" type="number"/>
                  <VariableCommand name="aod_state" expression="1" type="number"/>
                </Trigger>
                <Trigger action="exitAod">
                  <VariableCommand name="isAod" expression="0" type="number"/>
                  <VariableCommand name="aod_state" expression="0" type="number"/>
                </Trigger>
              </ExternalCommands>
            </Widget>
        """.trimIndent()
    }

    private fun number(value: Float): String {
        val safe = if (value == 0f) 0f else value
        return String.format(Locale.ROOT, "%.6f", safe).trimEnd('0').trimEnd('.').ifEmpty { "0" }
    }

    fun varConfig(): String =
        """<WidgetConfig><ImageSelect name="photo"><item>$PREVIEW_ENTRY</item></ImageSelect></WidgetConfig>"""

    fun writePackage(
        out: OutputStream,
        videoFile: File,
        previewJpeg: ByteArray,
        fit: Boolean,
        gesture: RearGestureMarker? = null,
        loop: Boolean = true,
        transform: ImageTransform? = null,
        info: RearVideoInfo? = null,
        viewport: RearViewport? = null,
    ) {
        require(videoFile.isFile && videoFile.length() > 0) { "video package source is empty" }
        require(previewJpeg.isNotEmpty()) { "preview is empty" }
        ZipOutputStream(out).use { zip ->
            fun putBytes(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            putBytes(
                "manifest.xml",
                manifest(fit, gesture, loop, transform, info, viewport).toByteArray(Charsets.UTF_8),
            )
            putBytes("var_config.xml", varConfig().toByteArray(Charsets.UTF_8))
            putBytes(PREVIEW_ENTRY, previewJpeg)
            zip.putNextEntry(ZipEntry(VIDEO_ENTRY))
            videoFile.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
    }

    suspend fun build(
        context: Context,
        uri: Uri,
        plan: RearVideoPlan,
        fit: Boolean,
        output: File,
        gesture: RearGestureMarker? = null,
        loop: Boolean? = null,
        transform: ImageTransform? = null,
        viewport: RearViewport = RearViewport.current(context),
    ) {
        val videoFile = try {
            File.createTempFile("rear-video-", ".mp4", context.cacheDir)
        } catch (_: Exception) {
            throw RearProblem("手机存储空间不足，无法准备背屏视频")
        }
        try {
            remuxVideoOnly(context, uri, plan, videoFile)
            val previewJpeg = if (plan.motionPhoto) {
                try {
                    RearPackage.encode(context, uri)
                } catch (_: Exception) {
                    throw RearProblem("动态照片封面无法读取，请检查图库授权")
                }
            } else {
                val poster = MediaProbe.poster(context.contentResolver, uri, 1080, 1080)
                    ?: throw RearProblem("视频无法生成背屏预览，请检查视频是否损坏")
                try {
                    encodeJpeg(poster.bitmap)
                } finally {
                    poster.bitmap.recycle()
                }
            }
            val estimate = videoFile.length() + previewJpeg.size.toLong() + 16_384L
            if (estimate > MAX_PACKAGE_BYTES) {
                throw RearProblem(
                    if (plan.motionPhoto) "动态照片视频过大，无法导入背屏（上限 180 MB）"
                    else "视频文件过大，无法导入背屏（上限 180 MB）",
                )
            }
            val loopVideo = loop ?: shouldLoop(context, plan)
            output.outputStream().use {
                writePackage(it, videoFile, previewJpeg, fit, gesture, loopVideo, transform, plan.info, viewport)
            }
            if (output.length() > MAX_PACKAGE_BYTES) throw RearProblem("背屏壁纸包超过 180 MB")
        } finally {
            videoFile.delete()
        }
    }

    private fun encodeJpeg(bitmap: android.graphics.Bitmap): ByteArray =
        ByteArrayOutputStream().use { out ->
            if (!bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)) {
                throw RearProblem("视频预览图编码失败")
            }
            out.toByteArray()
        }

    private fun remuxVideoOnly(context: Context, uri: Uri, plan: RearVideoPlan, output: File) {
        val afd = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r") }.getOrNull()
        val extractor = MediaExtractor()
        val readHint = if (plan.motionPhoto) "动态照片内嵌视频读取失败，请检查图库授权" else "背屏视频读取失败，请检查图库授权"
        val convertHint = if (plan.motionPhoto) "动态照片视频转换失败，请尝试其他 H.264/HEVC 动态照片" else "背屏视频转换失败，请尝试其他 H.264/HEVC MP4 视频"
        try {
            if (afd != null) {
                val total = MediaSourceBounds.length(
                    afd.declaredLength,
                    afd.parcelFileDescriptor.statSize,
                    afd.startOffset,
                )
                val slice = locateSlice(afd.startOffset, total, plan.range)
                    ?: throw RearProblem(if (plan.motionPhoto) "动态照片视频范围无效，请重新选择" else "视频范围无效，请重新选择")
                if (slice.length > 0) extractor.setDataSource(afd.fileDescriptor, slice.offset, slice.length)
                else if (slice.offset == 0L) extractor.setDataSource(afd.fileDescriptor)
                else throw RearProblem("视频范围无效，请重新选择")
            } else {
                if (plan.range != null) throw RearProblem("动态照片视频范围无法读取，请检查图库授权")
                extractor.setDataSource(context, uri, null)
            }
            var videoTrack = -1
            var sourceFormat: MediaFormat? = null
            var sawVideoTrack = false
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val trackMime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (trackMime.startsWith("video/")) {
                    sawVideoTrack = true
                    if (supportsVideoCodec(trackMime)) {
                        videoTrack = index
                        sourceFormat = format
                        break
                    }
                }
            }
            if (videoTrack < 0 || sourceFormat == null) {
                throw RearProblem(
                    if (sawVideoTrack) {
                        if (plan.motionPhoto) "动态照片内嵌视频暂仅支持 H.264/HEVC MP4" else "背屏视频暂仅支持 H.264/HEVC MP4"
                    } else {
                        if (plan.motionPhoto) "动态照片中未找到可播放视频轨" else "视频文件中未找到视频轨"
                    },
                )
            }

            val muxFormat = copyMuxerFormat(sourceFormat)
            val muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var started = false
            var stopped = false
            try {
                if (plan.info.rotation != 0) muxer.setOrientationHint(plan.info.rotation)
                val outTrack = muxer.addTrack(muxFormat)
                extractor.selectTrack(videoTrack)
                muxer.start()
                started = true
                val suggested = if (sourceFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    sourceFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                } else {
                    1_048_576
                }
                val buffer = ByteBuffer.allocate(suggested.coerceIn(1_048_576, MAX_MUX_INPUT_BYTES))
                val bufferInfo = MediaCodec.BufferInfo()
                var samples = 0
                while (true) {
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    val sampleTime = extractor.sampleTime
                    if (sampleTime >= 0) {
                        if (size > buffer.capacity()) throw RearProblem("视频样本过大，无法导入背屏")
                        buffer.position(0)
                        buffer.limit(size)
                        bufferInfo.set(0, size, sampleTime, muxerFlags(extractor.sampleFlags))
                        muxer.writeSampleData(outTrack, buffer, bufferInfo)
                        samples++
                        if (samples % 60 == 0 && output.length() > MAX_VIDEO_BYTES) {
                            throw RearProblem("视频文件过大，无法导入背屏（上限 180 MB）")
                        }
                    }
                    if (!extractor.advance()) break
                }
                if (samples == 0) throw RearProblem("视频无法读取有效画面")
                muxer.stop()
                stopped = true
            } catch (problem: RearProblem) {
                throw problem
            } catch (_: Exception) {
                throw RearProblem(convertHint)
            } finally {
                if (started && !stopped) runCatching { muxer.stop() }
                runCatching { muxer.release() }
            }
        } catch (problem: RearProblem) {
            throw problem
        } catch (_: Exception) {
            throw RearProblem(readHint)
        } finally {
            runCatching { extractor.release() }
            runCatching { afd?.close() }
        }
    }

    private fun copyMuxerFormat(source: MediaFormat): MediaFormat {
        val mime = source.getString(MediaFormat.KEY_MIME).orEmpty()
        val width = source.getInteger(MediaFormat.KEY_WIDTH)
        val height = source.getInteger(MediaFormat.KEY_HEIGHT)
        val target = MediaFormat.createVideoFormat(mime, width, height)
        copyInt(source, target, MediaFormat.KEY_MAX_INPUT_SIZE)
        copyInt(source, target, MediaFormat.KEY_BIT_RATE)
        listOf("profile", "level", "color-format", "color-standard", "color-transfer", "color-range")
            .forEach { copyInt(source, target, it) }
        listOf("csd-0", "csd-1", "hdr-static-info").forEach { copyBuffer(source, target, it) }
        return target
    }

    private fun copyInt(source: MediaFormat, target: MediaFormat, key: String) {
        if (source.containsKey(key)) runCatching { target.setInteger(key, source.getInteger(key)) }
    }

    private fun copyBuffer(source: MediaFormat, target: MediaFormat, key: String) {
        if (source.containsKey(key)) runCatching {
            val buffer = source.getByteBuffer(key) ?: return@runCatching
            val copy = buffer.duplicate()
            copy.position(0)
            target.setByteBuffer(key, copy)
        }
    }
}
