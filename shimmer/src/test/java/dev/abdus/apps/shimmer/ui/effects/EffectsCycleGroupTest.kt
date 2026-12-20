package dev.abdus.apps.shimmer.ui.effects

import android.app.Application
import android.os.Looper
import dev.abdus.apps.shimmer.p4.ScheduleStore
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EffectsCycleGroupTest {
    @Test fun groupAndConditionEditsKeepSelectionsOffAndSynchronizeUi() {
        val app: Application = RuntimeEnvironment.getApplication()
        val vm = EffectsViewModel(app, WallpaperTarget.HOME)
        val store = ScheduleStore(app)
        vm.toggleLockCycle(true); shadowOf(Looper.getMainLooper()).idle()
        assertTrue(vm.uiState.value.lockCycleEnabled)
        assertTrue(store.loadSettings().onLock && store.loadSettings().onScreenOff && store.loadSettings().onUnlock)
        vm.toggleLockCycle(false); shadowOf(Looper.getMainLooper()).idle()
        assertFalse(vm.uiState.value.lockCycleEnabled)
        assertTrue(vm.uiState.value.lockEnabled && vm.uiState.value.screenOffEnabled)
        assertTrue(vm.uiState.value.unlockEnabled)
        vm.toggleLockCycle(true); shadowOf(Looper.getMainLooper()).idle()
        assertTrue(vm.uiState.value.lockCycleEnabled); assertTrue(vm.uiState.value.unlockEnabled)
        vm.toggleLockCycle(false); shadowOf(Looper.getMainLooper()).idle()
        assertFalse(vm.uiState.value.lockCycleEnabled)
        assertFalse(ScheduleStore(app, WallpaperTarget.LOCK).loadSettings().lockCycleActive)
    }
}
