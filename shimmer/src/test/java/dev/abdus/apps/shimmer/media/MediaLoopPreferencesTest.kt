package dev.abdus.apps.shimmer.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p5.TransitionChoice
import dev.abdus.apps.shimmer.p5.TransitionSettings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaLoopPreferencesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    @Test fun loopEffectsDefaultOffAndAreIndependentByKindAndTarget() {
        assertEquals(TransitionChoice.NONE, MediaLoopPreferences.load(context, MediaKind.VIDEO, WallpaperTarget.HOME).choice)
        val next = TransitionSettings(choice = TransitionChoice.ZOOM, durationMillis = 1234)
        MediaLoopPreferences.save(context, MediaKind.VIDEO, WallpaperTarget.HOME, next)
        assertEquals(next, MediaLoopPreferences.load(context, MediaKind.VIDEO, WallpaperTarget.HOME))
        assertEquals(TransitionChoice.NONE, MediaLoopPreferences.load(context, MediaKind.VIDEO, WallpaperTarget.LOCK).choice)
        assertEquals(TransitionChoice.NONE, MediaLoopPreferences.load(context, MediaKind.MOTION_PHOTO, WallpaperTarget.HOME).choice)
    }
    @Test fun corruptPreferencesFallBackAndDurationIsBounded() {
        val prefs = context.getSharedPreferences("media_loop_HOME", Context.MODE_PRIVATE)
        prefs.edit().putString("VIDEO", "broken").commit()
        assertEquals(TransitionChoice.NONE, MediaLoopPreferences.load(context, MediaKind.VIDEO, WallpaperTarget.HOME).choice)
        prefs.edit().putInt("VIDEO", 5).commit()
        assertEquals(TransitionChoice.NONE, MediaLoopPreferences.load(context, MediaKind.VIDEO, WallpaperTarget.HOME).choice)
        MediaLoopPreferences.save(context, MediaKind.VIDEO, WallpaperTarget.HOME, TransitionSettings(durationMillis = 99999))
        assertEquals(5000, MediaLoopPreferences.load(context, MediaKind.VIDEO, WallpaperTarget.HOME).durationMillis)
    }
}
