package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.content.Intent
import android.net.Uri
import dev.abdus.apps.shimmer.ImageFolderRepository
import dev.abdus.apps.shimmer.WallpaperPreferences
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p2.PlaybackItem
import dev.abdus.apps.shimmer.p2.PlaybackSnapshot
import dev.abdus.apps.shimmer.p2.PlaybackSnapshotStore
import dev.abdus.apps.shimmer.p4.ScheduleDispatch
import dev.abdus.apps.shimmer.p4.ScheduleStore
import dev.abdus.apps.shimmer.p4.SwitchOutcome
import dev.abdus.apps.shimmer.ui.playback.PlaybackOrderUpdate
import dev.abdus.apps.shimmer.ui.playback.displayedItemId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class RearAction { PREVIOUS, NEXT, SELECT, APPLY, CHECK }

internal data class RearChoice(val id: String, val snapshot: PlaybackSnapshot, val freshAdvance: Boolean = false)

internal fun rearKeepAliveNeeded(rotating: Boolean, gesturesEnabled: Boolean, hasCurrent: Boolean): Boolean =
    rotating || (gesturesEnabled && hasCurrent)

internal fun restoredRearRotation(pauseAll: Boolean): Boolean = !pauseAll

/** 只在内存中试走队列。宿主没有确认前，不改变当前图片或历史。 */
internal fun rearChoice(
    snapshot: PlaybackSnapshot?,
    items: List<PlaybackItem>,
    action: RearAction,
    id: String? = null,
): RearChoice? {
    val player = PlaybackOrderUpdate.restored(snapshot, items)
    val current = player.current()?.id
    val request = when (action) {
        RearAction.CHECK -> return null
        RearAction.SELECT -> {
            if (id == null) return null
            if (id == current) return RearChoice(id, player.snapshot())
            player.requestSelected(id)
        }
        RearAction.APPLY -> if (current != null) return RearChoice(current, player.snapshot()) else player.requestNext()
        RearAction.NEXT -> player.requestNext()
        RearAction.PREVIOUS -> {
            val previous = player.requestPrevious()
            if (previous.item?.id != current) previous else {
                player.reject(previous.version)
                val ordered = player.orderedItems()
                if (ordered.isEmpty()) return null
                val index = ordered.indexOfFirst { it.id == current }
                val back = ordered[if (index <= 0) ordered.lastIndex else index - 1].id
                if (back == current) return RearChoice(back, player.snapshot())
                player.requestSelected(back)
            }
        }
    }
    val next = request.item ?: return null
    if (!player.commit(request.version)) return null
    return RearChoice(next.id, player.snapshot(), request.freshAdvance && !request.selected)
}

internal const val RearIdleStatusMessage = "通过 REAREye 连接原生背屏"

internal data class RearStatus(
    val message: String = RearIdleStatusMessage,
    val currentId: String? = null,
    val busy: Boolean = false,
    val rotating: Boolean = false,
    val seconds: Int = 60,
    val fit: Boolean = false,
    val gestures: Boolean = true,
    val revision: Long = 0,
    val pauseInAod: Boolean = true,
    val continueWhenMainScreenOff: Boolean = true,
    val displayState: RearDisplayState = RearDisplayState.UNKNOWN,
    val mainInteractive: Boolean = true,
    val carouselAllowed: Boolean = false,
    val pauseReason: String = "正在读取背屏状态",
    val attention: Boolean = false,
)

internal class RearRequests {
    private var last = 0L
    private var automatic = false
    @Synchronized fun issue(auto: Boolean): Long {
        automatic = auto
        return ++last
    }
    @Synchronized fun valid(ticket: Long) = last == ticket
    @Synchronized fun stop(): Boolean {
        if (automatic) ++last
        return automatic
    }
}

/**
 * 主应用拥有背屏队列与投递。自动节拍由 REAR ScheduleCoordinator 唯一驱动；
 * 本对象只执行单次切换，并在 AOD/显示状态变化时更新可执行策略。
 */
internal object RearPlayback {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val serial = Mutex()
    private val requests = RearRequests()
    private val state = MutableStateFlow(RearStatus())
    val status = state.asStateFlow()
    private var host: RearHost? = null
    private var repository: ImageFolderRepository? = null
    private var initialized = false
    // 复用存储实例的解码缓存。load 每次仍会检查快照原文和手动队列引用。
    private var storeOwner: Context? = null
    private lateinit var rearStore: PlaybackSnapshotStore
    @Synchronized internal fun snapshotStore(context: Context): PlaybackSnapshotStore {
        val app = context.applicationContext
        if (storeOwner !== app) {
            rearStore = PlaybackSnapshotStore(app, WallpaperTarget.REAR)
            storeOwner = app
        }
        return rearStore
    }
    private fun config(context: Context) = context.getSharedPreferences("rear_rotation", Context.MODE_PRIVATE)

    fun keepAliveNeeded(context: Context): Boolean {
        val app = context.applicationContext
        return state.value.rotating ||
            (RearGestureConfig.enabled(app) && snapshotStore(app).load()?.currentId != null)
    }

    @Synchronized fun syncService(context: Context): Boolean {
        init(context)
        val app = context.applicationContext
        refreshPolicyLocked(app)
        val service = Intent(app, RearRotationService::class.java)
        if (!keepAliveNeeded(app)) {
            app.stopService(service)
            return true
        }
        if (RearRotationService.isRunning) return true
        return try {
            app.startForegroundService(service)
            true
        } catch (_: RuntimeException) {
            false
        }
    }

    @Synchronized fun init(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        val prefs = config(app)
        state.value = state.value.copy(
            seconds = prefs.getInt("seconds", 60).coerceIn(5, 86400),
            fit = prefs.getBoolean("fit", false),
            gestures = prefs.getBoolean("gestures", true),
            rotating = restoredRearRotation(
                ScheduleStore(app, WallpaperTarget.REAR).loadSettings().pauseAll,
            ),
            pauseInAod = prefs.getBoolean("pause_in_aod", true),
            continueWhenMainScreenOff = prefs.getBoolean("continue_when_main_screen_off", true),
        )
        initialized = true
        refreshPolicyLocked(app)
    }

    private fun refreshPolicyLocked(app: Context): RearStatus {
        val current = state.value
        val decision = currentRearCarouselDecision(app, current.pauseInAod, current.continueWhenMainScreenOff)
        val next = current.copy(
            currentId = snapshotStore(app).load()?.currentId,
            displayState = decision.displayState,
            mainInteractive = decision.mainInteractive,
            carouselAllowed = decision.allowed,
            pauseReason = decision.reason,
        )
        if (next != current) state.value = next
        RearScheduleDispatcher.applyPolicy(app, next)
        return next
    }

    @Synchronized fun refreshPolicy(context: Context): RearStatus {
        init(context)
        return refreshPolicyLocked(context.applicationContext)
    }

    @Synchronized fun catalogChanged() {
        state.value = state.value.copy(revision = state.value.revision + 1)
    }

    @Synchronized fun settings(
        context: Context,
        seconds: Int = state.value.seconds,
        fit: Boolean = state.value.fit,
        gestures: Boolean = state.value.gestures,
    ) {
        init(context)
        require(seconds in 5..86400)
        config(context).edit().putInt("seconds", seconds).putBoolean("fit", fit)
            .putBoolean("gestures", gestures).apply()
        state.value = state.value.copy(
            seconds = seconds, fit = fit, gestures = gestures,
            revision = state.value.revision + 1,
        )
        syncService(context)
    }

    @Synchronized fun policySettings(
        context: Context,
        pauseInAod: Boolean = state.value.pauseInAod,
        continueWhenMainScreenOff: Boolean = state.value.continueWhenMainScreenOff,
    ) {
        init(context)
        config(context).edit()
            .putBoolean("pause_in_aod", pauseInAod)
            .putBoolean("continue_when_main_screen_off", continueWhenMainScreenOff)
            .apply()
        state.value = state.value.copy(
            pauseInAod = pauseInAod,
            continueWhenMainScreenOff = continueWhenMainScreenOff,
            revision = state.value.revision + 1,
        )
        refreshPolicy(context)
    }

    fun select(context: Context, id: String) = request(context, RearAction.SELECT, id)

    fun requestScheduled(
        context: Context,
        dispatch: ScheduleDispatch,
        onResult: (RearRequestResult) -> Unit,
    ): Job? = request(context, RearAction.NEXT, automatic = true, schedule = dispatch, onResult = onResult)

    @Synchronized fun request(
        context: Context,
        action: RearAction,
        id: String? = null,
        automatic: Boolean = false,
        schedule: ScheduleDispatch? = null,
        onResult: ((RearRequestResult) -> Unit)? = null,
    ): Job? {
        init(context)
        val app = context.applicationContext
        if (automatic) {
            val policy = refreshPolicyLocked(app)
            if (!state.value.rotating || !policy.carouselAllowed || state.value.busy) {
                val message = when {
                    !state.value.rotating -> "轮播未开启"
                    !policy.carouselAllowed -> policy.pauseReason
                    else -> "轮播正忙，略过本次"
                }
                onResult?.invoke(RearRequestResult(
                    confirmed = false, superseded = true, message = message,
                    outcome = SwitchOutcome.SUPERSEDED,
                ))
                return null
            }
        }
        val token = requests.issue(automatic)
        val fit = state.value.fit
        state.value = state.value.copy(
            busy = true,
            attention = false,
            message = when (action) {
                RearAction.CHECK -> "正在连接背屏…"
                RearAction.APPLY -> "正在应用到背屏…"
                else -> "正在切换背屏…"
            },
        )
        return scope.launch {
            var confirmed = false
            var superseded = false
            var outcome: SwitchOutcome? = null
            var catalogSize = 0
            var hadError = false
            val result = try {
                serial.withLock {
                    if (!requests.valid(token)) {
                        superseded = true
                        return@withLock "操作已被更新的请求取代"
                    }
                    val bridge = host ?: RearHost(app).also { host = it }
                    if (action == RearAction.CHECK) {
                        bridge.inspect()
                    } else {
                        val repo = repository ?: ImageFolderRepository(app, scope, WallpaperTarget.REAR).also { repository = it }
                        val store = snapshotStore(app)
                        val before = store.load()
                        val items = repo.getPlaybackItems()
                        catalogSize = items.size
                        val currentId = before?.displayedItemId()
                        if (schedule != null) {
                            if (items.isEmpty()) {
                                outcome = SwitchOutcome.NO_CANDIDATE
                                return@withLock "当前队列没有可播放的媒体"
                            }
                            if (currentId != null && items.size == 1 && items.first().id == currentId) {
                                outcome = SwitchOutcome.SKIP_SINGLE
                                return@withLock "队列只有当前媒体，无需切换"
                            }
                            if (schedule.conditional && currentId != null && items.any { it.id == currentId }) {
                                outcome = SwitchOutcome.RULE_KEEP
                                return@withLock "当前媒体仍在新规则目录中"
                            }
                        }
                        val choice = rearChoice(before, items, action, id) ?: run {
                            outcome = SwitchOutcome.NO_CANDIDATE
                            return@withLock "没有可播放的图片，请在背屏图库添加或启用图片"
                        }
                        val uri = Uri.parse(choice.id)
                        val video = bridge.resolveVideoPlan(uri)
                        val profile = rearMediaProfile(app, uri, video)
                        val resolved = resolveRearChoice(
                            WallpaperPreferences.create(app, WallpaperTarget.REAR), store, before, choice,
                            profile, RearViewport.current(app),
                        ) { previousUri ->
                            rearMediaProfile(app, previousUri, bridge.resolveVideoPlan(previousUri))
                        }
                        suspend fun valid(): Boolean = requests.valid(token) && store.load() == before &&
                            (!automatic || refreshPolicy(app).carouselAllowed) &&
                            repo.getPlaybackItems().any { it.id == choice.id }
                        if (!bridge.show(choice.id, fit, ::valid, transform = resolved.transform,
                                gesture = RearGestureConfig.marker(app), video = video)) {
                            if (automatic && !refreshPolicy(app).carouselAllowed) {
                                superseded = true
                                outcome = SwitchOutcome.SUPERSEDED
                                "背屏轮播已暂停，未切换"
                            } else "宿主未确认切换，请退出背屏编辑并重试"
                        } else if (valid() && store.compareAndSaveIfAllowed(before, resolved.snapshot,
                                publicationGuard = { block -> synchronized(requests) { block() } },
                                admit = { requests.valid(token) })) {
                            confirmed = true
                            if (!automatic) syncService(app) else refreshPolicy(app)
                            "已应用到背屏"
                        } else {
                            if (automatic && !refreshPolicy(app).carouselAllowed) {
                                superseded = true
                                outcome = SwitchOutcome.SUPERSEDED
                                "背屏轮播已暂停，未切换"
                            } else {
                                superseded = !requests.valid(token)
                                "队列已变化，请重新选择"
                            }
                        }
                    }
                }
            } catch (error: RearProblem) {
                hadError = true
                error.hint
            } catch (cancelled: CancellationException) {
                onResult?.invoke(RearRequestResult(false, true, "背屏切换已取消", catalogSize, SwitchOutcome.SUPERSEDED))
                throw cancelled
            } catch (_: SecurityException) {
                hadError = true
                "背屏拒绝访问，请检查 REAREye 授权"
            } catch (_: Exception) {
                hadError = true
                "背屏请求失败，请检查连接后重试"
            }
            val stillCurrent = requests.valid(token)
            val finalSuperseded = superseded || !stillCurrent
            val finalOutcome = outcome ?: when {
                confirmed -> SwitchOutcome.COMMITTED
                finalSuperseded -> SwitchOutcome.SUPERSEDED
                action == RearAction.CHECK && !hadError -> null
                else -> SwitchOutcome.DROPPED
            }
            val finalResult = RearRequestResult(
                confirmed = confirmed,
                superseded = finalSuperseded,
                message = result,
                catalogSize = catalogSize,
                outcome = finalOutcome,
            )
            synchronized(this@RearPlayback) {
                if (requests.valid(token)) {
                    if (automatic && !confirmed && outcome == null && !finalSuperseded) {
                        rotate(app, false)
                        state.value = state.value.copy(
                            busy = false,
                            message = "轮播已停止 · $result",
                            attention = true,
                        )
                    } else {
                        state.value = state.value.copy(
                            busy = false,
                            message = result,
                            attention = hadError || (automatic && outcome == null && !confirmed && !finalSuperseded),
                        )
                        if (confirmed && !automatic) {
                            RearScheduleDispatcher.manualCommit(app, "背屏手动切换")
                        }
                    }
                }
            }
            onResult?.invoke(finalResult)
        }
    }

    @Synchronized fun rotate(context: Context, enabled: Boolean) {
        init(context)
        val app = context.applicationContext
        val schedule = ScheduleStore(app, WallpaperTarget.REAR)
        schedule.updateSettings { settings ->
            if (settings.pauseAll == !enabled) settings else settings.copy(pauseAll = !enabled)
        }
        if (!enabled) {
            stopped()
            syncService(app)
            return
        }
        try {
            state.value = state.value.copy(rotating = true, message = "背屏轮播已开启", attention = false)
            check(syncService(app))
        } catch (_: RuntimeException) {
            schedule.updateSettings { settings ->
                if (settings.pauseAll) settings else settings.copy(pauseAll = true)
            }
            state.value = state.value.copy(
                rotating = false,
                message = "系统未允许启动背屏轮播",
                attention = true,
            )
            RearScheduleDispatcher.applyPolicy(app, state.value)
        }
    }

    @Synchronized fun stopped() {
        val automatic = requests.stop()
        if (state.value.rotating) {
            state.value = state.value.copy(
                rotating = false,
                busy = state.value.busy && !automatic,
                message = "轮播已停止",
            )
        }
    }
}
