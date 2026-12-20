package dev.abdus.apps.shimmer.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.abdus.apps.shimmer.WallpaperPreferences
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class FillSamplingTest {
    @Test fun modesPersistIndependentlyPerTargetAndInvalidValuesAreClamped(){
        val context=ApplicationProvider.getApplicationContext<Context>()
        val home=WallpaperPreferences.create(context,WallpaperTarget.HOME);val lock=WallpaperPreferences.create(context,WallpaperTarget.LOCK)
        assertEquals(0,home.getP3FillSampling());assertEquals(0,lock.getP3FillSampling())
        home.setP3FillSampling(1);lock.setP3FillSampling(2)
        assertEquals(1,WallpaperPreferences.create(context,WallpaperTarget.HOME).getP3FillSampling())
        assertEquals(2,WallpaperPreferences.create(context,WallpaperTarget.LOCK).getP3FillSampling())
        home.setP3FillSampling(99);assertEquals(2,home.getP3FillSampling())
    }
    @Test fun fillRetainsEnoughSamplesOnBothAxesEvenForExtremeRatios(){
        assertEquals(VideoBlurPlan.Size(86,192),VideoBlurPlan.fillSize(1080,2400))
        assertEquals(VideoBlurPlan.Size(32,192),VideoBlurPlan.fillSize(10,10000))
        assertEquals(VideoBlurPlan.Size(192,32),VideoBlurPlan.fillSize(10000,10))
        assertTrue(VideoBlurPlan.fillSize(8192,8192).width<=192)
    }
}
