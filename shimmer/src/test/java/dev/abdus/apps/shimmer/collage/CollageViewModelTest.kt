package dev.abdus.apps.shimmer.collage

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class CollageViewModelTest {
    @Test fun undoRedoAndSavedDraftKeepIndependentEditableLayers(){
        val app=ApplicationProvider.getApplicationContext<Application>();val state=SavedStateHandle()
        val vm=CollageViewModel(app,WallpaperTarget.HOME,state);val owner=ViewModelStore();owner.put("first",vm)
        val original=CollageDocument(layers=listOf(CollageLayer(id="one",uri="file:///a")))
        vm.open(original);vm.selected.value="one";vm.duplicate();assertEquals(2,vm.document.value!!.layers.size);assertTrue(vm.dirty)
        vm.undo();assertEquals(original,vm.document.value);assertFalse(vm.dirty)
        vm.redo();assertEquals(2,vm.document.value!!.layers.size)
        val restored=CollageViewModel(app,WallpaperTarget.HOME,SavedStateHandle(mapOf("draft" to state.get<String>("draft"),"original" to state.get<String>("original"))))
        owner.put("restored",restored);assertEquals(vm.document.value,restored.document.value);assertTrue(restored.dirty)
        restored.close();assertNull(restored.document.value);owner.clear()
    }
}
