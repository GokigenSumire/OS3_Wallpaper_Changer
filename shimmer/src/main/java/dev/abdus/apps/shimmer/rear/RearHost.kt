package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import dev.abdus.apps.shimmer.WallpaperPreferences
import dev.abdus.apps.shimmer.media.MediaKind
import dev.abdus.apps.shimmer.media.MediaPreferences
import dev.abdus.apps.shimmer.media.MediaProbe
import dev.abdus.apps.shimmer.media.MotionMode
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p3.ImageTransform
import hk.uwu.reareye.widgetapi.IRearWallpaperApiConnection
import hk.uwu.reareye.widgetapi.IRearWallpaperApiService
import hk.uwu.reareye.localtest.widgetapi.IRearWallpaperApiConnection as LocalConnection
import hk.uwu.reareye.localtest.widgetapi.IRearWallpaperApiService as LocalService
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal const val HOST = "com.xiaomi.subscreencenter"
internal enum class RearProtocol(namespace: String) {
    STANDARD("hk.uwu.reareye"), LOCAL("hk.uwu.reareye.localtest");

    val permission = "$namespace.permission.ACCESS_REAR_WIDGET_API"
    val action = "$namespace.wallpaperapi.REQUEST_HOOK_SERVICE"
}

/** 两个发行包的 Binder 描述符不同，每个回调只与同一发行包的服务配对。 */
internal class RearApi private constructor(
    val protocol: RearProtocol,
    val binder: android.os.IBinder,
    private val catalogReader: () -> Bundle,
    val switchWallpaper: (Int) -> Boolean,
    val transfer: (Int?, ParcelFileDescriptor, Bundle) -> Bundle?,
) {
    val catalog: Bundle get() = catalogReader()
    constructor(api: IRearWallpaperApiService) : this(
        RearProtocol.STANDARD, api.asBinder(), { api.catalog }, api::switchWallpaper,
        { id, fd, options ->
            if (id == null) api.importWallpaperPackage(fd, "OS3.mrc", null, options)
            else api.updateWallpaperPackage(id, fd, "OS3.mrc", null, options)
        },
    )
    constructor(api: LocalService) : this(
        RearProtocol.LOCAL, api.asBinder(), { api.catalog }, api::switchWallpaper,
        { id, fd, options ->
            if (id == null) api.importWallpaperPackage(fd, "OS3.mrc", null, options)
            else api.updateWallpaperPackage(id, fd, "OS3.mrc", null, options)
        },
    )
}

internal class RearProblem(val hint: String) : Exception(hint)

// 只展示固定提示，宿主原始异常可能含有用户路径或 URI。
internal fun rearImportHint(raw: String?): String {
    val error = raw.orEmpty().lowercase()
    return when {
        "owner_offline" in error -> "请在 LSPosed 启用主题壁纸作用域，打开一次主题壁纸后重试"
        "owner_stale" in error || "runtime file changed" in error -> "背屏目录已变化，请重新应用"
        "owner_denied" in error || "fchown" in error || "eperm" in error || "eacces" in error ->
            "背屏目录写入受限，请更新 REAREye 并检查背屏中心和主题壁纸作用域"
        "enospc" in error || "no space left" in error -> "手机存储空间不足，无法导入背屏壁纸"
        "owner_invalid" in error || "runtime.json" in error -> "背屏目录校验失败，已停止导入"
        "runtime dir" in error -> "无法创建背屏资源目录，请检查背屏服务权限"
        "host context" in error -> "背屏服务尚未就绪，请点亮背屏后重试"
        "manifest" in error || "zip" in error || "maml" in error -> "背屏壁纸包格式不兼容"
        else -> "背屏宿主未确认导入，请检查模块连接后重试"
    }
}

internal data class HostEntry(val id: Int, val name: String, val author: String, val imported: Boolean)
internal data class HostCatalog(val entries: List<HostEntry>, val current: Int?) {
    @Suppress("DEPRECATION")
    constructor(bundle: Bundle) : this(
        bundle.getParcelableArrayList<Bundle>("items")?.mapNotNull {
            if (!it.containsKey("wallpaperId")) null else HostEntry(
                it.getInt("wallpaperId"), it.getString("name").orEmpty(),
                it.getString("author").orEmpty(), it.getBoolean("imported"),
            )
        } ?: throw RearProblem("背屏目录格式不兼容，请检查 REAREye 版本"),
        bundle.getInt("currentWallpaperId").takeIf { bundle.containsKey("currentWallpaperId") },
    )
}

internal object RearPackage {
    private const val MAX_LONG_EDGE = 1600
    private const val BG_COLOR = "#FF101217"

    fun decode(context: Context, uri: Uri): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > MAX_LONG_EDGE) {
                decoder.setTargetSize(
                    (info.size.width * MAX_LONG_EDGE.toLong() / longest).toInt().coerceAtLeast(1),
                    (info.size.height * MAX_LONG_EDGE.toLong() / longest).toInt().coerceAtLeast(1),
                )
            }
        }
    }

    fun encodeBitmap(bitmap: Bitmap): ByteArray = ByteArrayOutputStream().use { bytes ->
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, bytes))
        bytes.toByteArray()
    }

    fun encode(context: Context, uri: Uri): ByteArray {
        val bitmap = decode(context, uri)
        return try {
            encodeBitmap(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    // 只输出重新编码的画面，不带路径、定位、原始文件或动态照片的视频段。
    fun write(
        out: OutputStream,
        jpeg: ByteArray,
        width: Int,
        height: Int,
        fit: Boolean,
        gesture: RearGestureMarker? = null,
        baked: Boolean = false,
    ) {
        require(width > 0 && height > 0 && jpeg.isNotEmpty())
        val scale = if (fit) "min" else "max"
        val vars = gesture?.xmlVars().orEmpty()
        val button = gesture?.xmlButton(width = "1080", height = "#rearH").orEmpty()
        val image = if (baked) {
            // 烘焙画布已包含背景和变换；保持比例铺满，不再次做 P3 平移或裁剪。
            """<Var name="zoom" expression="max(1080/$width,#rearH/$height)"/>
            <Image src="photo.jpg" x="540" y="#rearH/2" align="center" alignV="center" w="$width*#zoom" h="$height*#zoom"/>"""
        } else {
            """<Var name="zoom" expression="$scale(1080/$width,#rearH/$height)"/>
            <Image src="photo.jpg" x="540" y="#rearH/2" align="center" alignV="center" w="$width*#zoom" h="$height*#zoom"/>"""
        }
        val screen = """<Screen version="2" screenWidth="1080" frameRate="1">
            <VariableBinders><RearDisplayBinder name="display"/></VariableBinders>
            <Var name="rearH" expression="ifelse(gt(#display.width,0)*gt(#display.height,0),1080*#display.height/max(1,#display.width),#screen_height)"/>
            $vars
            <Rectangle w="1080" h="#rearH" fillColor="$BG_COLOR"/>
            $image
            $button
        </Screen>"""
        val preview = """<WidgetConfig><ImageSelect name="photo"><item>photo.jpg</item></ImageSelect></WidgetConfig>"""
        ZipOutputStream(out).use { zip ->
            fun entry(name: String, data: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
            entry("manifest.xml", screen.toByteArray(Charsets.UTF_8))
            entry("var_config.xml", preview.toByteArray(Charsets.UTF_8))
            entry("photo.jpg", jpeg)
        }
    }
}

/** 只复用自己创建且能从目录确认身份的两个位置，绝不删除宿主的壁纸。 */
internal class RearHost(
    private val context: Context,
    private val planVideo: (Context, Uri) -> RearVideoPlan? = RearVideoPackage::plan,
    private val writeVideo: suspend (Context, Uri, RearVideoPlan, Boolean, Boolean, ImageTransform?, File) -> Unit = { c, u, p, f, loop, transform, out ->
        RearVideoPackage.build(c, u, p, f, out, RearGestureConfig.marker(c), loop, transform)
    },
) {
    private val prefs = context.getSharedPreferences("rear_host", Context.MODE_PRIVATE)
    private val planCache = RearPlanCache()
    private val renderCache = RearRenderCache()
    @Volatile private var remote: RearApi? = null
    @Volatile private var hostUid = -1
    @Volatile private var pendingProtocol: RearProtocol? = null
    private val standard = object : IRearWallpaperApiConnection.Stub() {
        override fun onServiceConnected(service: IRearWallpaperApiService?) {
            if (Binder.getCallingUid() == hostUid && pendingProtocol == RearProtocol.STANDARD) {
                remote = service?.let { RearApi(it) }
            }
        }
    }
    private val local = object : LocalConnection.Stub() {
        override fun onServiceConnected(service: LocalService?) {
            if (Binder.getCallingUid() == hostUid && pendingProtocol == RearProtocol.LOCAL) {
                remote = service?.let { RearApi(it) }
            }
        }
    }

    private suspend fun connect(): RearApi {
        val protocols = RearProtocol.entries.filter {
            context.checkSelfPermission(it.permission) == PackageManager.PERMISSION_GRANTED
        }
        if (protocols.isEmpty()) {
            throw RearProblem("缺少背屏接口权限，请先安装带壁纸接口的 REAREye，再覆盖安装主应用")
        }
        hostUid = try {
            context.packageManager.getPackageUid(HOST, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            throw RearProblem("未找到小米背屏服务")
        }
        remote?.takeIf { it.protocol in protocols && it.binder.isBinderAlive }?.let { return it }
        for (protocol in protocols) {
            pendingProtocol = protocol
            remote = null
            val callback = when (protocol) {
                RearProtocol.STANDARD -> standard.asBinder()
                RearProtocol.LOCAL -> local.asBinder()
            }
            val request = Intent(protocol.action).setPackage(HOST)
                .putExtra("bundle", Bundle().apply { putBinder("binder", callback) })
            // 保持对方的调度配置不变。若两个包均已安装，只使用第一个应答的目标接口。
            repeat(2) {
                context.sendBroadcast(request)
                repeat(30) { attempt ->
                    if (attempt > 0) delay(50)
                    remote?.takeIf { it.protocol == protocol && it.binder.isBinderAlive }?.let { return it }
                }
            }
        }
        throw RearProblem("未连接背屏，请启用 REAREye 的背屏作用域并点亮背屏后重试")
    }

    suspend fun inspect(): String {
        val api = connect()
        val catalog = HostCatalog(api.catalog)
        val edition = if (api.protocol == RearProtocol.LOCAL) "本地测试版" else "标准版"
        return "已连接 REAREye $edition · 宿主共 ${catalog.entries.size} 项"
    }

    suspend fun show(
        uri: String,
        fit: Boolean,
        valid: suspend () -> Boolean,
        transform: ImageTransform? = null,
        gesture: RearGestureMarker? = null,
        video: RearVideoPlan?,
    ): Boolean {
        val api = connect()
        val parsed = Uri.parse(uri)
        val mime = runCatching { context.contentResolver.getType(parsed) }.getOrNull()
        val marker = gesture ?: RearGestureConfig.marker(context)
        val preferences = WallpaperPreferences.create(context, WallpaperTarget.REAR)
        val movingDefaults = preferences.getP3Defaults(true)
        val fillSampling = preferences.getP3FillSampling()
        val viewport = RearViewport.current(context)
        val videoFit = video?.let {
            rearMovingFitUsesContain(movingDefaults, it.info.width, it.info.height, viewport.width, viewport.height)
        } ?: fit
        val videoMode = video?.let { plan ->
            if (plan.motionPhoto) MediaPreferences.motionMode(context, WallpaperTarget.REAR)
            else MediaPreferences.playbackMode(context, MediaKind.VIDEO, WallpaperTarget.REAR)
        }
        val videoTransform = transform?.sanitized()?.let { if (video != null) it.copy(blurFill = false) else it }
        if (video != null && videoMode != MotionMode.STILL) {
            return publishVideo(
                api, parsed, video, videoFit, marker,
                transform = videoTransform,
                valid = valid,
            )
        }
        if (video != null) {
            val poster = try {
                if (video.motionPhoto) {
                    RearPackage.decode(context, parsed)
                } else {
                    MediaProbe.poster(context.contentResolver, parsed, 1080, 1080)?.bitmap
                        ?: throw RearProblem("视频无法生成背屏静态封面，请检查视频是否损坏")
                }
            } catch (problem: RearProblem) {
                throw problem
            } catch (_: Exception) {
                throw RearProblem(if (video.motionPhoto) "动态照片封面无法读取，请检查图库授权" else "视频无法生成背屏静态封面，请检查视频是否损坏")
            }
            val cover = try {
                val rendered = if (videoTransform != null) {
                    RearTransformRenderer.render(poster, videoTransform, viewport, fillSampling)
                } else poster
                try {
                    RearPackage.encodeBitmap(rendered)
                } finally {
                    if (rendered !== poster) rendered.recycle()
                }
            } catch (_: Exception) {
                throw RearProblem(if (video.motionPhoto) "动态照片封面无法读取，请检查图库授权" else "视频无法生成背屏静态封面，请检查视频是否损坏")
            } finally {
                if (!poster.isRecycled) poster.recycle()
            }
            return publish(
                api, cover,
                fit = if (videoTransform != null) false else videoFit,
                gesture = marker,
                baked = videoTransform != null,
                valid = valid,
            )
        }
        if (rearMediaKind(uri, mime) == RearMediaKind.VIDEO) {
            throw RearProblem("视频无法读取，请检查图库授权或重新扫描")
        }
        if (transform != null) {
            val rendered = try {
                renderedStaticImage(parsed, transform, viewport, fillSampling)
            } catch (_: Exception) {
                throw RearProblem("图片无法读取，请检查图库授权或重新扫描")
            }
            return publish(api, rendered.jpeg, fit = false, gesture = marker, baked = true, valid = valid)
        }
        val jpeg = try {
            RearPackage.encode(context, parsed)
        } catch (_: Exception) {
            throw RearProblem("图片无法读取，请检查图库授权或重新扫描")
        }
        return publish(api, jpeg, fit, gesture = marker, valid = valid)
    }

    internal suspend fun publish(
        api: RearApi,
        jpeg: ByteArray,
        fit: Boolean,
        gesture: RearGestureMarker? = null,
        baked: Boolean = false,
        valid: suspend () -> Boolean,
    ): Boolean {
        val material = if (gesture == null && !baked) jpeg else ByteArrayOutputStream().use { out ->
            out.write(jpeg)
            out.write(0)
            out.write((gesture?.digestMaterial().orEmpty() + "|baked=$baked").toByteArray(Charsets.UTF_8))
            out.toByteArray()
        }
        // REAREye 的托管目录校验只接受 24 位摘要后的 c/f；baked 已参与 material 摘要，不能追加 b。
        val suffix = if (fit) "f" else "c"
        val digest = MessageDigest.getInstance("SHA-256").digest(material)
            .take(12).joinToString("") { "%02x".format(it) } + suffix
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        return publishPrepared(api, "背屏 · $digest", valid) { file ->
            RearPackage.write(file.outputStream(), jpeg, bounds.outWidth, bounds.outHeight, fit, gesture, baked)
        }
    }

    internal suspend fun publishVideo(
        api: RearApi,
        uri: Uri,
        plan: RearVideoPlan,
        fit: Boolean,
        gesture: RearGestureMarker? = null,
        loop: Boolean = RearVideoPackage.shouldLoop(context, plan),
        transform: ImageTransform? = null,
        valid: suspend () -> Boolean,
    ): Boolean {
        val digest = RearVideoPackage.identity(uri.toString(), plan, fit, gesture, loop, transform)
        return publishPrepared(api, "背屏 · $digest", valid) { file ->
            writeVideo(context, uri, plan, fit, loop, transform, file)
        }
    }

    private suspend fun publishPrepared(
        api: RearApi,
        title: String,
        valid: suspend () -> Boolean,
        writePackage: suspend (File) -> Unit,
    ): Boolean {
        val owner = prefs.getString("owner", null) ?: ("OS3-" + UUID.randomUUID().toString()).also {
            check(prefs.edit().putString("owner", it).commit())
        }
        val catalog = HostCatalog(api.catalog)
        val slots = catalog.entries.filter { it.imported && it.author == owner }
        // 目录刷新可能晚于导入回执。未确认前不再新增，防止后台轮播反复写入同一图片。
        if (prefs.contains("pending")) {
            val pending = prefs.getInt("pending", 0)
            if (slots.none { it.id == pending } &&
                System.currentTimeMillis() - prefs.getLong("sentAt", 0L) in 0L..60_000L) {
                throw RearProblem("背屏目录仍在同步，请稍后重新应用")
            }
            prefs.edit().remove("pending").apply()
        }
        val cached = slots.firstOrNull { it.name == title }
        val id = if (cached != null) cached.id else {
            val replace = slots.firstOrNull { it.id != catalog.current }
            if (replace == null && slots.size >= 2) throw RearProblem("背屏目录未就绪，请刷新")
            if (!valid()) return false
            val result = send(api, title, owner, replace?.id, writePackage)
            if (!result.getBoolean("success") || !result.containsKey("wallpaperId")) {
                throw RearProblem(rearImportHint(result.getString("error")))
            }
            result.getInt("wallpaperId").also {
                if (replace == null) prefs.edit().putInt("pending", it).putLong("sentAt", System.currentTimeMillis()).apply()
            }
        }
        if (cached == null && !awaitMatch(api) { list ->
                list.entries.any { it.id == id && it.imported && it.author == owner && it.name == title }
            }) throw RearProblem("背屏目录尚未同步，请点亮背屏后重试")
        prefs.edit().remove("pending").apply()
        if (!valid()) return false
        if (!api.switchWallpaper(id)) throw RearProblem("宿主找不到该壁纸，请重试")
        return awaitMatch(api) { it.current == id }
    }

    private suspend fun awaitMatch(api: RearApi, match: (HostCatalog) -> Boolean): Boolean {
        repeat(REAR_CATALOG_POLL_ATTEMPTS) { attempt ->
            val wait = rearCatalogPollDelayMillis(attempt)
            if (wait > 0) delay(wait)
            if (match(HostCatalog(api.catalog))) return true
        }
        return false
    }

    internal fun resolveVideoPlan(uri: Uri): RearVideoPlan? {
        val stamp = RearContentStamp.read(context, uri) ?: return planVideo(context, uri)
        planCache.get(uri.toString(), stamp)?.let { return it.plan }
        return planVideo(context, uri)?.also { planCache.put(uri.toString(), stamp, it) }
            ?: run {
                planCache.put(uri.toString(), stamp, null)
                null
            }
    }

    private fun renderedStaticImage(
        uri: Uri,
        transform: ImageTransform,
        viewport: RearViewport,
        fillSampling: Int,
    ): RenderedRearImage {
        val stamp = RearContentStamp.read(context, uri)
            ?: return RearTransformRenderer.renderJpeg(context, uri, transform, viewport, fillSampling)
        val key = RearRenderKey(
            uri = uri.toString(),
            stamp = stamp,
            transform = transform.sanitized(),
            viewWidth = viewport.renderWidth,
            viewHeight = viewport.renderHeight,
            fillSampling = fillSampling,
        )
        renderCache.get(key)?.let { return it }
        return RearTransformRenderer.renderJpeg(context, uri, transform, viewport, fillSampling)
            .also { renderCache.put(key, it) }
    }

    private suspend fun send(
        api: RearApi,
        title: String,
        owner: String,
        replace: Int?,
        writePackage: suspend (File) -> Unit,
    ): Bundle {
        val file = try {
            File.createTempFile("rear-", ".mrc", context.cacheDir)
        } catch (_: Exception) {
            throw RearProblem("手机存储空间不足，无法准备背屏壁纸包")
        }
        try {
            writePackage(file)
            if (file.length() > RearVideoPackage.MAX_PACKAGE_BYTES) {
                throw RearProblem("背屏壁纸包过大，无法导入")
            }
            val options = Bundle().apply {
                putString("metaTitleFallback", title)
                putString("metaTitleZhCn", title)
                putString("metaAuthor", owner)
                putBoolean("metaSupportAon", false)
            }
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                api.transfer(replace, fd, options)
            } ?: throw RearProblem("背屏没有返回导入结果")
        } finally {
            file.delete()
        }
    }
}
