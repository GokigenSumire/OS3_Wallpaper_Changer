package dev.abdus.apps.shimmer.ui.navigation

import dev.abdus.apps.shimmer.p10.WallpaperTarget
import org.junit.Assert.*
import org.junit.Test

class WallpaperTargetUiTest {
    @Test fun everyPageHasSeparateTargetSavedStateKeys() {
        val keys = WallpaperTarget.entries.flatMap { target ->
            listOf("gallery", "playback", "effects", "settings").map { WallpaperTargetUi.stateKey(it, target) }
        }
        assertEquals(12, keys.toSet().size)
        assertEquals("HOME:playback", WallpaperTargetUi.stateKey("playback", WallpaperTarget.HOME))
        assertEquals("LOCK:playback", WallpaperTargetUi.stateKey("playback", WallpaperTarget.LOCK))
    }

    @Test fun sameViewModelClassIsKeyedByTargetAndDifferentClassesDoNotShareKeys() {
        assertNotEquals(WallpaperTargetUi.viewModelKey("Gallery", WallpaperTarget.HOME),
            WallpaperTargetUi.viewModelKey("Gallery", WallpaperTarget.LOCK))
        assertNotEquals(WallpaperTargetUi.viewModelKey("Gallery", WallpaperTarget.LOCK),
            WallpaperTargetUi.viewModelKey("Playback", WallpaperTarget.LOCK))
    }

    @Test fun restoredTargetIsExactAndInvalidSavedNameSafelyFallsBackHome() {
        assertEquals(WallpaperTarget.LOCK, WallpaperTargetUi.restoreTarget("LOCK"))
        assertEquals(WallpaperTarget.HOME, WallpaperTargetUi.restoreTarget("HOME"))
        assertEquals(WallpaperTarget.HOME, WallpaperTargetUi.restoreTarget("lock"))
        assertEquals(WallpaperTarget.HOME, WallpaperTargetUi.restoreTarget(""))
        assertEquals(WallpaperTarget.HOME, WallpaperTargetUi.restoreTarget("SHARED"))
    }

    @Test fun targetLabelsAreExplicitAndLockCannotReachLegacyHomeEditor() {
        assertEquals("背屏", WallpaperTargetUi.label(WallpaperTargetUi.restoreTarget("REAR")))
        assertEquals("桌面", WallpaperTargetUi.label(WallpaperTarget.HOME))
        assertEquals("锁屏", WallpaperTargetUi.label(WallpaperTarget.LOCK))
        assertTrue(WallpaperTargetUi.canOpenLegacyEditor(WallpaperTarget.HOME))
        assertFalse(WallpaperTargetUi.canOpenLegacyEditor(WallpaperTarget.LOCK))
    }

    @Test fun unsupportedRearIsAbsentEvenWithARestoredRearSelection() {
        val supported = WallpaperTargetUi.supportedTargets(rearSupported = false)
        val visible = WallpaperTargetUi.visibleTargets(supported, emptySet())
        assertEquals(listOf(WallpaperTarget.HOME, WallpaperTarget.LOCK), visible)
        assertEquals(WallpaperTarget.HOME, WallpaperTargetUi.resolveTarget("REAR", visible))
    }

    @Test fun hidingTheActiveTargetUsesTheFirstRemainingTargetInDisplayOrder() {
        val supported = WallpaperTargetUi.supportedTargets(rearSupported = true)
        val hidden = WallpaperTargetUi.updateVisibility(supported, emptySet(), WallpaperTarget.LOCK, visible = false)
        val visible = WallpaperTargetUi.visibleTargets(supported, hidden)
        assertEquals(listOf(WallpaperTarget.HOME, WallpaperTarget.REAR), visible)
        assertEquals(WallpaperTarget.HOME, WallpaperTargetUi.resolveTarget("LOCK", visible))
        assertEquals(WallpaperTarget.REAR, WallpaperTargetUi.resolveTarget("REAR", visible))
    }

    @Test fun soleVisibleTargetIsProtectedAndCanBeReplacedAfterEnablingAnother() {
        val supported = WallpaperTargetUi.supportedTargets(rearSupported = true)
        val hidden = setOf(WallpaperTarget.HOME, WallpaperTarget.LOCK)
        assertEquals(hidden, WallpaperTargetUi.updateVisibility(supported, hidden, WallpaperTarget.REAR, visible = false))
        val withLock = WallpaperTargetUi.updateVisibility(supported, hidden, WallpaperTarget.LOCK, visible = true)
        val withoutRear = WallpaperTargetUi.updateVisibility(supported, withLock, WallpaperTarget.REAR, visible = false)
        assertEquals(listOf(WallpaperTarget.LOCK), WallpaperTargetUi.visibleTargets(supported, withoutRear))
    }

    @Test fun allHiddenImportedSettingsKeepASupportedRouteAvailable() {
        val supported = WallpaperTargetUi.supportedTargets(rearSupported = false)
        val hidden = WallpaperTarget.entries.toSet()
        assertEquals(listOf(WallpaperTarget.HOME), WallpaperTargetUi.visibleTargets(supported, hidden))
        assertEquals(hidden, WallpaperTargetUi.updateVisibility(supported, hidden, WallpaperTarget.REAR, visible = true))
    }

    @Test fun staleBackdropReadCannotPublishAfterNewReadInSameTarget() {
        val reads = TargetBackdropReads()
        val old = reads.begin()
        val current = reads.begin()
        assertFalse(reads.isLatest(old))
        assertTrue(reads.isLatest(current))
    }

    @Test fun backdropReadCountersArePerTargetAndDoNotInvalidateTheOtherDomain() {
        val home = TargetBackdropReads()
        val lock = TargetBackdropReads()
        val homeRead = home.begin()
        val lockRead = lock.begin()
        lock.begin()
        assertTrue(home.isLatest(homeRead))
        assertFalse(lock.isLatest(lockRead))
    }
}
