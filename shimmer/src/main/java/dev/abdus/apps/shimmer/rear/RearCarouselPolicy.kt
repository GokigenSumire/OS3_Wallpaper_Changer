package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.PowerManager
import android.view.Display

/** Rear display states that affect the carousel. Unknown is never treated as running. */
internal enum class RearDisplayState(val label: String) {
    NORMAL_ON("正常亮起"),
    AOD("背屏 AOD"),
    SCREEN_OFF("背屏熄灭"),
    UNKNOWN("状态未知"),
}

internal data class RearCarouselDecision(
    val allowed: Boolean,
    val displayState: RearDisplayState,
    val mainInteractive: Boolean,
    val pauseInAod: Boolean,
    val continueWhenMainScreenOff: Boolean,
    val reason: String,
) {
    val summary: String get() = if (allowed) "允许轮播 · ${displayState.label}" else "暂停轮播 · $reason"
}

internal fun rearDisplayStateOf(state: Int): RearDisplayState = when (state) {
    Display.STATE_ON -> RearDisplayState.NORMAL_ON
    Display.STATE_DOZE, Display.STATE_DOZE_SUSPEND -> RearDisplayState.AOD
    Display.STATE_OFF -> RearDisplayState.SCREEN_OFF
    else -> RearDisplayState.UNKNOWN
}

/**
 * The single truth table for REAR automatic switching.
 *
 * - back display ON + main interactive: normal bright screen
 * - back display DOZE / DOZE_SUSPEND: AOD (paused by default)
 * - back display ON + main non-interactive: AOD blocked / kept bright; allowed only by the
 *   explicit "continue while main screen is off" switch
 * - back display OFF / unknown: never allowed
 */
internal fun rearCarouselAllowed(
    displayState: RearDisplayState,
    mainInteractive: Boolean,
    pauseInAod: Boolean,
    continueWhenMainScreenOff: Boolean,
): Boolean = when (displayState) {
    RearDisplayState.NORMAL_ON -> mainInteractive || continueWhenMainScreenOff
    RearDisplayState.AOD -> !pauseInAod
    RearDisplayState.SCREEN_OFF, RearDisplayState.UNKNOWN -> false
}

internal fun rearCarouselDecision(
    displayState: RearDisplayState,
    mainInteractive: Boolean,
    pauseInAod: Boolean,
    continueWhenMainScreenOff: Boolean,
): RearCarouselDecision {
    val allowed = rearCarouselAllowed(displayState, mainInteractive, pauseInAod, continueWhenMainScreenOff)
    val reason = when {
        allowed -> "允许"
        displayState == RearDisplayState.AOD -> "背屏处于 AOD"
        displayState == RearDisplayState.NORMAL_ON && !mainInteractive -> "主屏已息屏，未允许继续轮播"
        displayState == RearDisplayState.SCREEN_OFF -> "背屏未显示"
        else -> "无法确认背屏显示状态"
    }
    return RearCarouselDecision(
        allowed = allowed,
        displayState = displayState,
        mainInteractive = mainInteractive,
        pauseInAod = pauseInAod,
        continueWhenMainScreenOff = continueWhenMainScreenOff,
        reason = reason,
    )
}

internal fun rearDisplayState(context: Context): RearDisplayState {
    val displays = runCatching {
        context.applicationContext.getSystemService(DisplayManager::class.java)?.displays?.toList().orEmpty()
    }.getOrDefault(emptyList())
    val rear = displays.filter { it.displayId != Display.DEFAULT_DISPLAY }
        .sortedWith(compareBy<Display> { if (it.displayId == 1) 0 else 1 }.thenBy { it.displayId })
        .firstOrNull() ?: return RearDisplayState.UNKNOWN
    return rearDisplayStateOf(rear.state)
}

internal fun mainScreenInteractive(context: Context): Boolean =
    runCatching {
        context.applicationContext.getSystemService(PowerManager::class.java)?.isInteractive ?: true
    }.getOrDefault(true)

internal fun currentRearCarouselDecision(context: Context, pauseInAod: Boolean, continueWhenMainScreenOff: Boolean): RearCarouselDecision =
    rearCarouselDecision(
        displayState = rearDisplayState(context),
        mainInteractive = mainScreenInteractive(context),
        pauseInAod = pauseInAod,
        continueWhenMainScreenOff = continueWhenMainScreenOff,
    )
