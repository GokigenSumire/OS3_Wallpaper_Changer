package dev.abdus.apps.shimmer.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class MediaRepeatPreferencesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    @Test fun legacyModesRetainTheirMeaningsWithoutCountKey() {
        val prefs = context.getSharedPreferences("p11_media", Context.MODE_PRIVATE)
        for ((mode, count) in listOf(MotionMode.LOOP to 0, MotionMode.ONCE to 1, MotionMode.STILL to 0)) {
            prefs.edit().clear().putString("video_mode", mode.name).commit()
            assertEquals(count, MediaPreferences.playbackCount(context, MediaKind.VIDEO))
            assertEquals(mode, MediaPreferences.playbackMode(context, MediaKind.VIDEO))
        }
    }
    @Test fun countsAreIndependentAndBuiltInLoopRestoresUnlimited() {
        MediaPreferences.setPlaybackCount(context, MediaKind.VIDEO, 999)
        MediaPreferences.setPlaybackCount(context, MediaKind.MOTION_PHOTO, 3)
        assertEquals(999, MediaPreferences.playbackCount(context, MediaKind.VIDEO))
        assertEquals(3, MediaPreferences.playbackCount(context, MediaKind.MOTION_PHOTO))
        MediaPreferences.setPlaybackMode(context, MediaKind.VIDEO, MotionMode.LOOP)
        assertEquals(0, MediaPreferences.playbackCount(context, MediaKind.VIDEO))
        assertEquals(3, MediaPreferences.playbackCount(context, MediaKind.MOTION_PHOTO))
        MediaPreferences.setPlaybackCount(context, MediaKind.MOTION_PHOTO, 1)
        assertEquals(MotionMode.ONCE, MediaPreferences.motionMode(context))
    }
    @Test fun corruptOrInvalidCountDefaultsToUnlimitedAndWritesRejectOutOfRange() {
        val prefs = context.getSharedPreferences("p11_media", Context.MODE_PRIVATE)
        prefs.edit().putString("video_mode", "LOOP").putString("video_repeat_count", "bad").commit()
        assertEquals(0, MediaPreferences.playbackCount(context, MediaKind.VIDEO))
        for (bad in listOf(-1, 1, 1000, Int.MAX_VALUE)) {
            prefs.edit().putInt("video_repeat_count", bad).commit()
            assertEquals(0, MediaPreferences.playbackCount(context, MediaKind.VIDEO))
        }
        assertThrows(IllegalArgumentException::class.java) { MediaPreferences.setPlaybackCount(context, MediaKind.VIDEO, -1) }
        assertThrows(IllegalArgumentException::class.java) { MediaPreferences.setPlaybackCount(context, MediaKind.VIDEO, 1000) }
    }
}
