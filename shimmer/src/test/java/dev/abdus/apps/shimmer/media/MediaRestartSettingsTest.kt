package dev.abdus.apps.shimmer.media

import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class MediaRestartSettingsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    @Test fun legacySelectedTriggersDeriveEnabledAndOffPreservesSelection() {
        MediaPreferences.setRestartOnLock(context, true)
        assertEquals(MediaRestartSettings(true, true, true), MediaPreferences.restartSettings(context))
        MediaPreferences.setRestartSettings(context, MediaPreferences.restartSettings(context).withEnabled(false))
        assertEquals(MediaRestartSettings(false, true, true), MediaPreferences.restartSettings(context))
        MediaPreferences.setRestartSettings(context, MediaPreferences.restartSettings(context).withEnabled(true))
        assertEquals(MediaRestartSettings(true, true, true), MediaPreferences.restartSettings(context))
    }
    @Test fun bothHiddenConditionsStayEnabledRegardlessOfOldFlags() {
        val first = MediaRestartSettings(false, false, false).withEnabled(true)
        assertEquals(MediaRestartSettings(true, true, true), first)
        MediaPreferences.setRestartSettings(context, first.copy(onLock = false, onUnlock = false))
        assertEquals(MediaRestartSettings(true, true, true),MediaPreferences.restartSettings(context))
    }
    @Test fun corruptMasterAndConditionsCannotEnableRestart() {
        context.getSharedPreferences("p11_media", Context.MODE_PRIVATE).edit()
            .putString("restart_enabled", "bad").putString("restart_on_lock", "bad").commit()
        assertEquals(MediaRestartSettings(false, true, true), MediaPreferences.restartSettings(context))
    }
}
