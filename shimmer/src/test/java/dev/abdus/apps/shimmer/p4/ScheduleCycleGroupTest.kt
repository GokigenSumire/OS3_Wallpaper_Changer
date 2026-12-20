package dev.abdus.apps.shimmer.p4

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class ScheduleCycleGroupTest {
    private fun now(ms: Long, interactive: Boolean = true, locked: Boolean = false) =
        ScheduleNow(ms, 1_800_000_000_000L + ms, ZoneId.of("UTC"), 1, interactive, locked)
    @Test fun legacyFlagsRemainEffectiveAndFirstEnableSelectsAllConditions() {
        assertFalse(ScheduleSettings().lockCycleActive)
        assertTrue(ScheduleSettings(onUnlock = true).lockCycleActive)
        val all = ScheduleSettings().withLockCycleEnabled(true)
        assertTrue(all.lockCycleActive && all.onLock && all.onScreenOff && all.onUnlock)
        val off = all.withLockCycleEnabled(false)
        assertFalse(off.lockCycleActive); assertTrue(off.onLock && off.onScreenOff && off.onUnlock)
        assertEquals(all, off.withLockCycleEnabled(true))
    }
    @Test fun disabledCycleGroupSuppressesLockScreenOffAndUnlock() {
        val settings = ScheduleSettings(onLock = true, onScreenOff = true, onUnlock = true, lockCycleEnabled = false)
        val machine = ScheduleMachine(settings, ScheduleState())
        assertNull(machine.onVisibility(true, now(0)).dispatch)
        assertNull(machine.onScreenOff(now(5000, false, true)).dispatch)
        assertNull(machine.onVisibility(true, now(10_000, true, true)).dispatch)
        assertNull(machine.onUserPresent(now(15_000)).dispatch)
    }
    @Test fun disabledCycleGroupDoesNotDisableIndependentInterval() {
        val settings = ScheduleSettings(interval = IntervalSettings(true, 10, IntervalUnit.SECONDS), onUnlock = true, lockCycleEnabled = false)
        val machine = ScheduleMachine(settings, ScheduleState())
        machine.onVisibility(true, now(0))
        assertEquals(setOf(ScheduleReason.INTERVAL), machine.evaluate(now(10_000)).dispatch!!.reasons)
    }
}
