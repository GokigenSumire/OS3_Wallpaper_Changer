package dev.abdus.apps.shimmer.rear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p2.PlaybackOrder
import dev.abdus.apps.shimmer.p2.PlaybackSnapshot
import dev.abdus.apps.shimmer.p2.PlaybackSnapshotStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RearSnapshotReuseTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val writer = PlaybackSnapshotStore(app, WallpaperTarget.REAR)

    @Test fun pollingReusesDecodedManualQueueUntilAnotherWriterCommits() {
        val ids = List(1000) { "item-$it" }
        writer.save(PlaybackSnapshot(order = PlaybackOrder.MANUAL, queueIds = ids, currentId = ids.first()))
        val reader = RearPlayback.snapshotStore(app)
        val first = requireNotNull(reader.load())
        repeat(60) {
            assertSame(reader, RearPlayback.snapshotStore(app))
            assertSame(first, reader.load())
        }
        writer.save(first.copy(currentId = ids.last(), queueIds = ids.reversed()))
        assertEquals(ids.last(), reader.load()?.currentId)
        assertEquals(ids.reversed(), reader.load()?.queueIds)
        assertFalse(reader.compareAndSave(first, first))
        writer.clear()
        assertNull(reader.load())
    }

    @Test fun invalidRuntimeNeverRevivesCachedItem() {
        writer.save(PlaybackSnapshot(currentId = "rear"))
        val reader = RearPlayback.snapshotStore(app)
        assertEquals("rear", reader.load()?.currentId)
        val prefs = app.getSharedPreferences(PlaybackSnapshotStore.nameFor(WallpaperTarget.REAR), Context.MODE_PRIVATE)
        prefs.edit().putString(PlaybackSnapshotStore.SNAPSHOT_KEY, "{bad").apply()
        assertNull(reader.load())
        writer.clear()
    }
}
