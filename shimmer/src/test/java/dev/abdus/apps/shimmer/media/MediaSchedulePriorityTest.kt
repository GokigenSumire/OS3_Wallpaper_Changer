package dev.abdus.apps.shimmer.media

import dev.abdus.apps.shimmer.p4.*
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class MediaSchedulePriorityTest {
    private fun dispatch(seq:Long)=ScheduleDispatch(seq,setOf(ScheduleReason.INTERVAL))
    @Test fun lockCycleReasonsAreHigherPriorityAndOrdinaryDuesAreNot(){
        for(reason in LOCK_CYCLE_REASONS)assertTrue(MediaSchedulePriority.isLockSwitch(ScheduleDispatch(1,setOf(reason))))
        assertFalse(MediaSchedulePriority.isLockSwitch(dispatch(1)))
        assertFalse(MediaSchedulePriority.isLockSwitch(ScheduleDispatch(1,setOf(ScheduleReason.DAILY,ScheduleReason.RULE))))
    }
    @Test fun mediaHeldIntervalCannotConsumeOrDelayTheNextLockCycleSlot(){
        fun now(ms:Long, locked:Boolean=false)=ScheduleNow(ms,1_800_000_000_000L+ms,ZoneId.of("UTC"),1,true,locked)
        val machine=ScheduleMachine(ScheduleSettings(interval=IntervalSettings(true,10,IntervalUnit.SECONDS),onLock=true,onUnlock=true),ScheduleState())
        machine.onVisibility(true,now(0));val first=machine.evaluate(now(10_000)).dispatch!!
        machine.onOutcome(first.seq,SwitchOutcome.HELD_MEDIA,now(10_000))
        val next=machine.onScreenOff(now(10_100,true)).dispatch
        assertNotNull(next);assertTrue(next!!.reasons.any{it in LOCK_CYCLE_REASONS})
        assertNull(machine.onUserPresent(now(10_200)).dispatch)
    }
    @Test fun manualIntentRejectsAlreadyPostedDuesAndClearsHeldMediaSwitch(){
        val gate=MediaSchedulePriority();val asset=Any();gate.hold(asset,dispatch(2))
        assertEquals(2L,gate.manual(4)?.seq);assertFalse(gate.hasHeld)
        assertFalse(gate.admits(dispatch(3)));assertFalse(gate.admits(dispatch(4)));assertTrue(gate.admits(dispatch(5)))
    }
    @Test fun multipleDuesCoalesceIntoOneCompletionAndCannotConsumeAnotherAsset(){
        val gate=MediaSchedulePriority();val asset=Any()
        assertNull(gate.hold(asset,dispatch(1)));assertEquals(1L,gate.hold(asset,dispatch(2))?.seq)
        assertNull(gate.take(Any()));assertEquals(2L,gate.take(asset)?.seq);assertNull(gate.take(asset))
    }
    @Test fun reportingAnOlderSupersededDueDoesNotClearTheNewHeldDue(){
        val gate=MediaSchedulePriority();val asset=Any();gate.hold(asset,dispatch(1));gate.hold(asset,dispatch(2));gate.forget(dispatch(1))
        assertEquals(2L,gate.take(asset)?.seq)
    }
    @Test fun onlyPlayableMediaWithCompletionSwitchEnabledDelaysSchedules(){
        assertTrue(MediaSchedulePriority.waits(MediaKind.VIDEO,true,MotionMode.LOOP,MediaFrameState.VIDEO))
        assertTrue(MediaSchedulePriority.waits(MediaKind.MOTION_PHOTO,true,MotionMode.ONCE,MediaFrameState.WAITING_NEXT))
        assertTrue(MediaSchedulePriority.waits(MediaKind.VIDEO,true,MotionMode.LOOP,MediaFrameState.WAITING_LOOP))
        for(state in listOf(MediaFrameState.FALLBACK_ERROR,MediaFrameState.FALLBACK_HDR,MediaFrameState.FALLBACK_TIMEOUT,MediaFrameState.ENDED))
            assertFalse(MediaSchedulePriority.waits(MediaKind.VIDEO,true,MotionMode.LOOP,state))
        assertFalse(MediaSchedulePriority.waits(MediaKind.IMAGE,true,MotionMode.LOOP,MediaFrameState.VIDEO))
        assertFalse(MediaSchedulePriority.waits(MediaKind.VIDEO,false,MotionMode.LOOP,MediaFrameState.VIDEO))
        assertFalse(MediaSchedulePriority.waits(MediaKind.VIDEO,true,MotionMode.STILL,MediaFrameState.STILL))
    }
    @Test fun mediaCompletionOverridesConditionalRuleKeepButStillSkipsASingleItem(){
        val rule=ScheduleDispatch(1,setOf(ScheduleReason.RULE))
        assertEquals(SwitchOutcome.RULE_KEEP,ScheduledSwitchPolicy.decide(rule,listOf("a","b"),"a"))
        assertNull(ScheduledSwitchPolicy.decide(rule,listOf("a","b"),"a",mediaCompletion=true))
        assertEquals(SwitchOutcome.SKIP_SINGLE,ScheduledSwitchPolicy.decide(rule,listOf("a"),"a",mediaCompletion=true))
    }
    @Test fun heldMediaDispatchRemainsCommittableAndRestartsIntervalOnlyOnce(){
        fun now(ms:Long)=ScheduleNow(ms,1_700_000_000_000L+ms,ZoneId.of("UTC"),1,true,false)
        val machine=ScheduleMachine(ScheduleSettings(interval=IntervalSettings(true,10,IntervalUnit.SECONDS)),ScheduleState())
        machine.onVisibility(true,now(0));val dispatch=machine.evaluate(now(10_000)).dispatch!!
        machine.onOutcome(dispatch.seq,SwitchOutcome.HELD_MEDIA,now(10_000))
        machine.onCommitted(dispatch.seq,2,now(15_000))
        assertNull(machine.evaluate(now(15_001)).dispatch)
        assertNull(machine.evaluate(now(24_999)).dispatch)
        assertNotNull(machine.evaluate(now(25_000)).dispatch)
    }
}
