package dev.abdus.apps.shimmer.media

import android.content.Context
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaTargetPreferencesTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val home = WallpaperTarget.HOME
    private val lock = WallpaperTarget.LOCK
    @Test fun legacySharedValuesRemainTheOtherTargetsBaselineAfterTheFirstWrite() {
        val legacy=context.getSharedPreferences("p11_media",Context.MODE_PRIVATE)
        legacy.edit().putString("video_mode","LOOP").putInt("video_repeat_count",7)
            .putString("motion_mode","STILL").putBoolean("video_sound",true)
            .putBoolean("restart_enabled",true).commit()
        assertEquals(7,MediaPreferences.playbackCount(context,MediaKind.VIDEO,home))
        assertEquals(7,MediaPreferences.playbackCount(context,MediaKind.VIDEO,lock))
        MediaPreferences.setPlaybackCount(context,MediaKind.VIDEO,2,home)
        MediaPreferences.setSoundEnabled(context,MediaKind.VIDEO,false,home)
        MediaPreferences.setRestartSettings(context,MediaRestartSettings(false,true,true),home)
        assertEquals(7,MediaPreferences.playbackCount(context,MediaKind.VIDEO,lock))
        assertTrue(MediaPreferences.soundEnabled(context,MediaKind.VIDEO,lock))
        assertTrue(MediaPreferences.restartSettings(context,lock).enabled)
        assertEquals(MotionMode.STILL,MediaPreferences.motionMode(context,lock))
        assertEquals(7,legacy.getInt("video_repeat_count",0));assertTrue(legacy.getBoolean("video_sound",false))
        MediaPreferences.setPlaybackCount(context,MediaKind.VIDEO,9,lock)
        assertEquals(2,MediaPreferences.playbackCount(context,MediaKind.VIDEO,home))
    }
    @Test fun bothMediaKindsKeepIndependentModesAndCountsInBothDirections() {
        for(kind in listOf(MediaKind.VIDEO,MediaKind.MOTION_PHOTO)) {
            MediaPreferences.setPlaybackCount(context,kind,2,home)
            MediaPreferences.setPlaybackCount(context,kind,3,lock)
            MediaPreferences.setPlaybackMode(context,kind,MotionMode.STILL,home)
            assertEquals(MotionMode.LOOP,MediaPreferences.playbackMode(context,kind,lock))
            assertEquals(3,MediaPreferences.playbackCount(context,kind,lock))
            MediaPreferences.setPlaybackMode(context,kind,MotionMode.ONCE,lock)
            assertEquals(MotionMode.STILL,MediaPreferences.playbackMode(context,kind,home))
            assertEquals(1,MediaPreferences.playbackCount(context,kind,lock))
        }
    }
    @Test fun oneTargetsMuteCannotStopTheOtherAndNotificationMuteDisablesAllTargets() {
        MediaPreferences.setSoundEnabled(context,MediaKind.VIDEO,true,lock)
        MediaPreferences.setSoundEnabled(context,MediaKind.VIDEO,false,home)
        assertTrue(MediaPreferences.anySoundEnabled(context))
        assertFalse(MediaPreferences.soundEnabled(context,MediaKind.VIDEO,home))
        assertTrue(MediaPreferences.soundEnabled(context,MediaKind.VIDEO,lock))
        MediaPreferences.setSoundEnabled(context,MediaKind.MOTION_PHOTO,true,home)
        MediaPreferences.disableAllSound(context)
        assertFalse(MediaPreferences.anySoundEnabled(context))
        for(target in WallpaperTarget.values()) for(kind in listOf(MediaKind.VIDEO,MediaKind.MOTION_PHOTO))
            assertFalse(MediaPreferences.soundEnabled(context,kind,target))
    }
    @Test fun restartGroupsAndHiddenConditionsAreTargetLocal() {
        MediaPreferences.setRestartSettings(context,MediaRestartSettings(true,false,false),lock)
        assertFalse(MediaPreferences.restartSettings(context,home).enabled)
        assertEquals(MediaRestartSettings(true,true,true),MediaPreferences.restartSettings(context,lock))
        MediaPreferences.setRestartSettings(context,MediaRestartSettings(true,true,true),home)
        MediaPreferences.setRestartSettings(context,MediaRestartSettings(false,true,true),lock)
        assertTrue(MediaPreferences.restartSettings(context,home).enabled)
        assertFalse(MediaPreferences.restartSettings(context,lock).enabled)
    }
    @Test fun corruptTargetValuesUseSafeDefaultsWithoutTouchingTheOtherTarget() {
        MediaPreferences.setPlaybackCount(context,MediaKind.VIDEO,5,lock)
        context.getSharedPreferences("p11_media",Context.MODE_PRIVATE).edit()
            .putString("HOME:video_repeat_count","bad").putString("HOME:video_sound","bad").commit()
        assertEquals(0,MediaPreferences.playbackCount(context,MediaKind.VIDEO,home))
        assertFalse(MediaPreferences.soundEnabled(context,MediaKind.VIDEO,home))
        assertEquals(5,MediaPreferences.playbackCount(context,MediaKind.VIDEO,lock))
    }
}
