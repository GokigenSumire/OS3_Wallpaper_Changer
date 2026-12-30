package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p4.ScheduleCoordinator
import dev.abdus.apps.shimmer.p4.ScheduleDispatch
import dev.abdus.apps.shimmer.p4.ScheduleTarget
import dev.abdus.apps.shimmer.p4.SwitchOutcome

internal data class RearRequestResult(
    val confirmed: Boolean,
    val superseded: Boolean,
    val message: String,
    val catalogSize: Int = 0,
    val outcome: SwitchOutcome? = null,
)

internal fun rearScheduleOutcome(result: RearRequestResult): SwitchOutcome = result.outcome ?: when {
    result.confirmed -> SwitchOutcome.COMMITTED
    result.superseded -> SwitchOutcome.SUPERSEDED
    else -> SwitchOutcome.DROPPED
}

/**
 * The one formal REAR schedule target. It lives in the app process, registers with the REAR
 * ScheduleCoordinator while keepalive is needed, and submits every host switch back as a single
 * COMMITTED/OUTCOME result. Manual gestures and selections invalidate scheduled work.
 */
internal object RearScheduleDispatcher : ScheduleTarget {
    const val ID = "rear-wallpaper"

    private val main = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var coordinator: ScheduleCoordinator? = null
    private var registered = false
    private var lastVisible: Boolean? = null
    private var lastBlocked: Boolean? = null

    /** Called from any thread; all coordinator calls are marshalled to the main thread. */
    fun applyPolicy(context: Context, status: RearStatus) {
        val app = context.applicationContext
        val hasCurrent = status.currentId != null
        val keepAlive = rearKeepAliveNeeded(status.rotating, RearGestureConfig.enabled(app), hasCurrent)
        val visible = status.rotating && hasCurrent
        val blocked = !status.carouselAllowed
        val reason = status.pauseReason
        main.post {
            appContext = app
            val schedule = ScheduleCoordinator.get(app, WallpaperTarget.REAR)
            coordinator = schedule
            if (keepAlive && !registered) {
                schedule.register(ID, this)
                registered = true
                lastVisible = null
                lastBlocked = null
            }
            if (!keepAlive && registered) {
                schedule.unregister(ID)
                registered = false
                lastVisible = null
                lastBlocked = null
                return@post
            }
            if (!registered) return@post
            if (lastVisible != visible) {
                schedule.onVisibility(ID, visible)
                lastVisible = visible
            }
            if (lastBlocked != blocked) {
                schedule.onPolicyPause(ID, blocked, reason)
                lastBlocked = blocked
            }
        }
    }

    fun unregister() {
        main.post {
            if (registered) coordinator?.unregister(ID)
            registered = false
            lastVisible = null
            lastBlocked = null
        }
    }

    fun manualCommit(context: Context, detail: String) {
        val app = context.applicationContext
        main.post {
            if (registered) ScheduleCoordinator.get(app, WallpaperTarget.REAR).onManualCommit(ID, detail)
        }
    }

    override fun onScheduledSwitch(dispatch: ScheduleDispatch) {
        val app = appContext
        if (app == null) {
            main.post { coordinator?.onOutcome(ID, dispatch.seq, SwitchOutcome.DROPPED, "背屏上下文未就绪") }
            return
        }
        RearPlayback.requestScheduled(app, dispatch) { result ->
            main.post {
                if (!registered) return@post
                val schedule = coordinator ?: return@post
                val outcome = rearScheduleOutcome(result)
                if (outcome == SwitchOutcome.COMMITTED) {
                    schedule.onCommitted(ID, dispatch.seq, result.catalogSize)
                } else {
                    schedule.onOutcome(ID, dispatch.seq, outcome, result.message)
                }
            }
        }
    }

    override fun onScheduleCatalogChanged() {
        RearPlayback.catalogChanged()
    }

    override fun canExecuteScheduledSwitch(dispatch: ScheduleDispatch): Boolean {
        val app = appContext ?: return false
        val status = RearPlayback.refreshPolicy(app)
        return status.rotating && status.carouselAllowed && status.currentId != null
    }
}
