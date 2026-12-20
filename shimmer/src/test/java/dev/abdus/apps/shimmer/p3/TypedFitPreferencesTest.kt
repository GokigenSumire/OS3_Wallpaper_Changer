package dev.abdus.apps.shimmer.p3

import android.content.Context
import dev.abdus.apps.shimmer.WallpaperPreferences
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class TypedFitPreferencesTest {
    @Test fun explicitCopyPreferenceDefaultsToSmartAndIsIsolatedByTarget() {
        val home=WallpaperPreferences.create(context);val lock=WallpaperPreferences.create(context,WallpaperTarget.LOCK)
        assertEquals(0,home.autoCopyCount());assertEquals(0,lock.autoCopyCount())
        home.setAutoCopyCount(3);home.setAutoCopyEnabled(true)
        assertEquals(3,WallpaperPreferences.create(context).autoCopyCount());assertEquals(0,lock.autoCopyCount())
        home.setAutoCopyEnabled(false);assertEquals(3,home.autoCopyCount())
        try { home.setAutoCopyCount(4);fail("越界份数必须拒绝") } catch (_:IllegalArgumentException) { }
        assertEquals(3,home.autoCopyCount())
    }
    private val context:Context get()=RuntimeEnvironment.getApplication()
    @Test fun changingEitherTypeDoesNotChangeTheOtherOrTheOtherWallpaperTarget() {
        val home=WallpaperPreferences.create(context);val lock=WallpaperPreferences.create(context,WallpaperTarget.LOCK)
        home.setP3DefaultFitMode(FitMode.FIT_HEIGHT)
        assertEquals(FitMode.FIT_HEIGHT,home.getP3Defaults().fitMode);assertTrue(home.getP3Defaults(true).smartFit)
        home.setP3DefaultFitMode(FitMode.FIT_WIDTH,true)
        assertEquals(FitMode.FIT_HEIGHT,home.getP3Defaults().fitMode);assertEquals(FitMode.FIT_WIDTH,home.getP3Defaults(true).fitMode)
        home.setAutoCopyEnabled(true);assertTrue(home.autoCopyEnabled());assertFalse(lock.autoCopyEnabled())
        assertTrue(lock.getP3Defaults().smartFit&&lock.getP3Defaults(true).smartFit)
    }
    @Test fun legacyFitIsReadForBothUntilTheFirstIndependentEdit() {
        context.getSharedPreferences("shimmer_wallpaper_prefs",Context.MODE_PRIVATE).edit().putString(WallpaperPreferences.KEY_P3_DEFAULT_FIT_MODE,"CONTAIN").commit()
        val prefs=WallpaperPreferences.create(context)
        assertEquals(FitMode.CONTAIN,prefs.getP3Defaults(true).fitMode)
        prefs.setP3SmartFit()
        assertTrue(prefs.getP3Defaults().smartFit);assertEquals(FitMode.CONTAIN,prefs.getP3Defaults(true).fitMode)
    }
    @Test fun postDecodeTypeSpecificNonSmartChoiceReplacesOnlyDefaultPlacement() {
        val resolved=TransformResolution.resolveCurrentPlacement(null,null,P3Defaults(smartFit=true))
        val fixed=P3Defaults(fitMode=FitMode.FIT_WIDTH)
        assertEquals(FitMode.FIT_WIDTH,TransformResolution.adaptFit(resolved,fixed,100,200,900,2000).transform.fitMode)
        val saved=resolved.copy(fromDefault=false,transform=ImageTransform(fitMode=FitMode.CONTAIN))
        assertEquals(saved,TransformResolution.adaptFit(saved,fixed,100,200,900,2000))
    }
}
