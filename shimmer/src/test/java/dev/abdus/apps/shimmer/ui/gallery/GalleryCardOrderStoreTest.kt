package dev.abdus.apps.shimmer.ui.gallery

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GalleryCardOrderStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    @Test fun targetsPersistIndependentlyAndSurviveNewStoreInstances() {
        val home = GalleryCardOrderStore(context, WallpaperTarget.HOME)
        val lock = GalleryCardOrderStore(context, WallpaperTarget.LOCK)
        home.save(listOf("b", "a"));lock.save(listOf("x", "y"))
        assertEquals(listOf("b", "a"), GalleryCardOrderStore(context, WallpaperTarget.HOME).load())
        assertEquals(listOf("x", "y"), GalleryCardOrderStore(context, WallpaperTarget.LOCK).load())
    }
    @Test fun corruptDataFallsBackWithoutChangingTheSourceSet() {
        val p = context.getSharedPreferences("corrupt-card-order", Context.MODE_PRIVATE)
        p.edit().putString("order", "{").commit()
        assertEquals(listOf("a", "b"), GalleryCardOrder.reconcile(listOf("a", "b"), GalleryCardOrderStore(p).load()))
    }
    @Test fun aFailedCommitIsReportedAndThePreviousOrderRemains() {
        val p = context.getSharedPreferences("failed-card-order", Context.MODE_PRIVATE)
        GalleryCardOrderStore(p).save(listOf("a", "b"))
        val failing = object : SharedPreferences by p {
            override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor by p.edit() {
                override fun putString(key: String?, value: String?): android.content.SharedPreferences.Editor = this
                override fun commit() = false
            }
        }
        assertThrows(IllegalStateException::class.java) { GalleryCardOrderStore(failing).save(listOf("b", "a")) }
        assertEquals(listOf("a", "b"), GalleryCardOrderStore(p).load())
    }
    @Test fun duplicateOrderIsRejectedBeforeWriting() {
        val p = context.getSharedPreferences("duplicate-card-order", Context.MODE_PRIVATE)
        GalleryCardOrderStore(p).save(listOf("a", "b"))
        assertThrows(IllegalArgumentException::class.java) { GalleryCardOrderStore(p).save(listOf("a", "a")) }
        assertEquals(listOf("a", "b"), GalleryCardOrderStore(p).load())
    }
}
