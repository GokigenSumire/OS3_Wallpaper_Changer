package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import dev.abdus.apps.shimmer.WallpaperPreferences
import dev.abdus.apps.shimmer.WallpaperUtil
import dev.abdus.apps.shimmer.database.ShimmerDatabase
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p2.*
import dev.abdus.apps.shimmer.p4.ScheduleStore
import dev.abdus.apps.shimmer.p5.TransitionSettingsStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RearIsolationTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()

    @Test fun allThreeDomainsAreDisjoint() {
        val names = WallpaperTarget.entries.flatMap {
            listOf(ShimmerDatabase.nameFor(it), PlaybackSnapshotStore.nameFor(it),
                PlaybackSnapshotStore.manualNameFor(it), SourcePreviewOverrides.nameFor(it),
                ScheduleStore.nameFor(it), TransitionSettingsStore.nameFor(it))
        }
        assertEquals(18, names.distinct().size)
        val target = WallpaperTarget.REAR
        WallpaperPreferences.create(app, target).setImageEnabled("same", false)
        PlaybackSnapshotStore(app, target).save(PlaybackSnapshot(currentId = "same", historyIds = listOf("same"), historyCursor = 0))
        for (other in listOf(WallpaperTarget.HOME, WallpaperTarget.LOCK)) {
            assertFalse(WallpaperPreferences.create(app, other).getDisabledImages().contains("same"))
            assertNull(PlaybackSnapshotStore(app, other).load())
        }
        assertTrue(WallpaperPreferences.create(app, target).getDisabledImages().contains("same"))
        assertEquals("same", PlaybackSnapshotStore(app, target).load()?.currentId)
        assertEquals(WallpaperUtil.PickerLaunchResult.FAILED, WallpaperUtil.openWallpaperPicker(app, target))
        assertFalse(WallpaperUtil.isActiveWallpaper(app, target))
    }

    @Test fun zeroAndNegativeWallpaperIdsAreValidAndMissingIsNotZero() {
        val data = Bundle()
        data.putParcelableArrayList("items", arrayListOf(Bundle().apply {
            putInt("wallpaperId", -7)
            putString("author", "owner")
            putString("name", "photo")
            putBoolean("imported", true)
        }))
        assertNull(HostCatalog(data).current)
        data.putInt("currentWallpaperId", 0)
        assertEquals(0, HostCatalog(data).current)
        data.putInt("currentWallpaperId", -7)
        assertEquals(HostEntry(-7, "photo", "owner", true), HostCatalog(data).entries.single())
        assertEquals(-7, HostCatalog(data).current)
    }

    @Test(expected = RearProblem::class) fun missingCatalogIsNotAnEmptyHost() {
        HostCatalog(Bundle())
    }
}
