package dev.abdus.apps.shimmer.media

import dev.abdus.apps.shimmer.p4.ScheduleDispatch

/** Main-thread arbitration: user intent supersedes older dues; media completion coalesces them. */
class MediaSchedulePriority {
    private var manualBarrier = 0L
    @Volatile private var held: Pair<Any, ScheduleDispatch>? = null
    val hasHeld: Boolean get() = held != null
    fun manual(latestSequence: Long): ScheduleDispatch? {
        manualBarrier = maxOf(manualBarrier, latestSequence)
        return clear()
    }
    fun admits(dispatch: ScheduleDispatch): Boolean = dispatch.seq > manualBarrier
    fun hold(asset: Any, dispatch: ScheduleDispatch): ScheduleDispatch? {
        val previous = held?.second
        held = asset to dispatch
        return previous
    }
    fun take(asset: Any): ScheduleDispatch? = held?.takeIf { it.first === asset }?.second?.also { held = null }
    fun forget(dispatch: ScheduleDispatch) { if (held?.second?.seq == dispatch.seq) held = null }
    fun clear(): ScheduleDispatch? = held?.second.also { held = null }
    companion object {
        fun isLockSwitch(dispatch: ScheduleDispatch): Boolean = dispatch.reasons.any { it in dev.abdus.apps.shimmer.p4.LOCK_CYCLE_REASONS }
        fun waits(kind: MediaKind?, enabled: Boolean, mode: MotionMode, state: MediaFrameState?): Boolean =
            kind != null && kind != MediaKind.IMAGE && enabled && mode != MotionMode.STILL &&
                state in setOf(MediaFrameState.PREPARING, MediaFrameState.VIDEO, MediaFrameState.WAITING_NEXT, MediaFrameState.WAITING_LOOP)
    }
}
