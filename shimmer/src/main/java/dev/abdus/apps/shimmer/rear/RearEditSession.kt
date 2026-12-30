package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.net.Uri
import dev.abdus.apps.shimmer.ImageFolderRepository
import dev.abdus.apps.shimmer.WallpaperPreferences
import dev.abdus.apps.shimmer.p0.P0Diagnostics
import dev.abdus.apps.shimmer.p2.PlaybackSnapshotStore
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p3.ImageTransform
import dev.abdus.apps.shimmer.p3.LiveEditBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface RearEditOpen {
    data class Ready(val session: RearEditSession) : RearEditOpen
    data class Failed(val message: String) : RearEditOpen
}

internal fun rearEditProblem(context: Context, uri: Uri): String? {
    val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
    if (rearMediaKind(uri.toString(), mime) == RearMediaKind.VIDEO) {
        val plan = runCatching { RearVideoPackage.plan(context, uri) }.getOrNull()
        if (plan == null) return "无法读取视频尺寸，请检查图库授权或重新扫描。"
    }
    return null
}

/**
 * REAR 目标的单图编辑会话。只读写 rear_playback 和 rear_wallpaper_prefs，
 * 不创建 Engine、不修改 HOME/LOCK 的变换或宿主槽位；保存后由 RearPlayback 重新投递。
 */
internal class RearEditSession private constructor(
    context: Context,
    val viewport: RearViewport,
    override var image: LiveEditBridge.EditImage,
) : LiveEditBridge.EditSession {
    private val app = context.applicationContext
    private val store = PlaybackSnapshotStore(app, WallpaperTarget.REAR)
    private val preferences = WallpaperPreferences.create(app, WallpaperTarget.REAR)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override var active: Boolean = true
        private set

    var onPreview: ((ImageTransform, Long) -> Unit)? = null
    var onImageChanged: ((LiveEditBridge.EditImage, Uri) -> Unit)? = null

    private fun compatible(transform: ImageTransform?): ImageTransform? =
        transform?.let { if (image.blurFillSupported) it.sanitized() else it.sanitized().copy(blurFill = false) }

    override fun preview(transform: ImageTransform, inputUptimeMillis: Long) {
        val safe = compatible(transform) ?: return
        if (active) onPreview?.invoke(safe, inputUptimeMillis)
    }

    override fun apply(transform: ImageTransform?) {
        if (!active) return
        store.commitImageTransformIfAllowed(image.imageId, compatible(transform), admit = { true })
    }

    override fun save(transform: ImageTransform?, saveUptimeMillis: Long) {
        if (!active) return
        active = false
        val id = image.imageId
        val accepted = runCatching {
            store.commitImageTransformIfAllowed(id, compatible(transform), admit = { true })
        }.getOrDefault(false)
        if (accepted) {
            P0Diagnostics.event("P13_REAR_EDIT", "SAVE_COMMITTED", "reset=${transform == null}")
            RearPlayback.request(app, RearAction.APPLY)
        } else {
            P0Diagnostics.event("P13_REAR_EDIT", "SAVE_REJECTED", "reset=${transform == null}")
        }
        scope.cancel()
    }

    override fun cancel() {
        if (!active) return
        active = false
        scope.cancel()
    }

    override fun statusLine(): String =
        "背屏媒体编辑 · ${viewport.width}×${viewport.height} · 保存后通过本安装两个槽位重新应用到背屏"

    override fun step(
        forward: Boolean,
        saveFirst: Boolean,
        transform: ImageTransform?,
        onDone: (LiveEditBridge.StepResult?) -> Unit,
    ) {
        if (!active) {
            onDone(null)
            return
        }
        scope.launch {
            try {
                if (saveFirst) {
                    store.commitImageTransformIfAllowed(image.imageId, compatible(transform), admit = { active })
                }
                val before = store.load()
                val items = withContext(Dispatchers.IO) {
                    ImageFolderRepository(app, scope, WallpaperTarget.REAR).getPlaybackItems()
                }
                val choice = rearChoice(before, items, if (forward) RearAction.NEXT else RearAction.PREVIOUS)
                if (choice == null) {
                    onDone(LiveEditBridge.StepResult.NoCandidate)
                    return@launch
                }
                val targetUri = Uri.parse(choice.id)
                val profile = withContext(Dispatchers.IO) { rearMediaProfile(app, targetUri) } ?: run {
                    val problem = withContext(Dispatchers.IO) { rearEditProblem(app, targetUri) }
                    onDone(LiveEditBridge.StepResult.Failed(problem ?: "无法读取下一张图片"))
                    return@launch
                }
                val resolved = withContext(Dispatchers.IO) {
                    resolveRearChoice(preferences, store, before, choice, profile, viewport) { rearMediaProfile(app, it) }
                }
                val next = editImageFor(choice.id, viewport, profile, resolved, preferences)
                val committed = store.compareAndSaveIfAllowed(before, resolved.snapshot, admit = { active })
                if (!committed) {
                    onDone(LiveEditBridge.StepResult.Failed("队列已变化，请重新选择"))
                    return@launch
                }
                if (!active) {
                    onDone(null)
                    return@launch
                }
                image = next
                onImageChanged?.invoke(next, targetUri)
                RearPlayback.request(app, RearAction.APPLY)
                onDone(LiveEditBridge.StepResult.Success(next))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (active) onDone(LiveEditBridge.StepResult.Failed("读取下一张失败"))
            }
        }
    }

    companion object {
        fun open(context: Context, requestedId: String?): RearEditOpen {
            val app = context.applicationContext
            val appContext = context
            val store = PlaybackSnapshotStore(app, WallpaperTarget.REAR)
            val snapshot = store.load()
            val id = requestedId ?: snapshot?.currentId
            if (id.isNullOrBlank()) {
                return RearEditOpen.Failed("当前没有可编辑的背屏媒体，请先在播放页应用一张图片、动态照片或视频。")
            }
            if (snapshot == null || (snapshot.currentId != id && id !in snapshot.queueIds && id !in snapshot.historyIds)) {
                return RearEditOpen.Failed("这张背屏媒体已不在当前队列中，请返回播放页重新选择。")
            }
            val uri = Uri.parse(id)
            val profile = rearMediaProfile(appContext, uri) ?: return RearEditOpen.Failed(
                rearEditProblem(appContext, uri) ?: "无法读取媒体尺寸，请检查图库授权后重新扫描。",
            )
            val viewport = RearViewport.current(appContext)
            RearPlayback.init(appContext)
            RearPlayback.syncService(appContext)
            val preferences = WallpaperPreferences.create(app, WallpaperTarget.REAR)
            val resolved = resolveRearChoice(preferences, store, snapshot, RearChoice(id, snapshot), profile, viewport) {
                rearMediaProfile(app, it)
            }
            val image = editImageFor(id, viewport, profile, resolved, preferences)
            return RearEditOpen.Ready(RearEditSession(appContext, viewport, image))
        }

        private fun editImageFor(
            id: String,
            viewport: RearViewport,
            profile: RearMediaProfile,
            resolved: RearResolvedChoice,
            preferences: WallpaperPreferences,
        ): LiveEditBridge.EditImage {
            val dimensions = profile.dimensions
            return LiveEditBridge.EditImage(
                imageId = id,
                sourceWidth = dimensions.width,
                sourceHeight = dimensions.height,
                viewWidth = viewport.renderWidth,
                viewHeight = viewport.renderHeight,
                original = resolved.transform,
                defaults = resolved.defaults,
                enabled = id !in preferences.getDisabledImages(),
                blurFillSupported = !profile.moving,
            )
        }
    }
}
