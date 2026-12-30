package dev.abdus.apps.shimmer.collage

import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import dev.abdus.apps.shimmer.database.ShimmerDatabase
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class CollageStoreTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private fun source():File=File(context.filesDir,"original.png").also{f->Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888).also{it.eraseColor(Color.RED);f.outputStream().use{o->it.compress(Bitmap.CompressFormat.PNG,100,o)};it.recycle()}}
    @After fun close(){for(name in listOf("INSTANCE","LOCK_INSTANCE","REAR_INSTANCE")){val field=ShimmerDatabase::class.java.getDeclaredField(name).apply{isAccessible=true};(field.get(null)as?ShimmerDatabase)?.close();field.set(null,null)}}
    @Test fun projectsSurviveReloadAndTargetsAreIndependent(){
        val home=CollageStore(context,WallpaperTarget.HOME);val d=CollageDocument(id="one",layers=listOf(CollageLayer(uri="file:///a")))
        home.write(d);assertEquals(listOf(d),CollageStore(context,WallpaperTarget.HOME).list());assertTrue(CollageStore(context,WallpaperTarget.LOCK).list().isEmpty())
        assertThrows(IllegalArgumentException::class.java){home.write(d.copy(layers=listOf(d.layers[0].copy(x=Float.NaN))))}
        assertEquals(d,home.list().single())
    }
    @Test fun publishingAndEditingKeepsOneSourceAndOneImageWithoutChangingOriginal()=runBlocking {
        val original=source();val before=original.readBytes();val store=CollageStore(context,WallpaperTarget.HOME)
        val doc=CollageDocument(id="published",width=256,height=512,layers=listOf(CollageLayer(uri=Uri.fromFile(original).toString())))
        store.publish(doc);val dao=ShimmerDatabase.getInstance(context).p1SourceDao();val first=dao.getSourceImages("collage:published").single()
        dao.setSourceEnabled("collage:published",false,"test")
        store.publish(doc.copy(name="改名",layers=CollageLayout.duplicate(doc,doc.layers[0].id).layers))
        val images=dao.getSourceImages("collage:published");assertEquals(1,images.size);assertEquals(first.id,images[0].id);assertNotEquals(first.uri,images[0].uri)
        assertEquals(1,dao.getSources().size);assertFalse(dao.getSource("collage:published")!!.enabled)
        assertArrayEquals(before,original.readBytes());assertTrue(File(Uri.parse(images[0].uri).path!!).isFile)
        assertEquals(2,store.list().single().layers.size)
    }
    @Test fun failedDecodeCannotReplacePublishedSource()=runBlocking {
        val store=CollageStore(context,WallpaperTarget.HOME);val original=source()
        val doc=CollageDocument(id="preserved",width=256,height=512,layers=listOf(CollageLayer(uri=Uri.fromFile(original).toString())))
        store.publish(doc);val dao=ShimmerDatabase.getInstance(context).p1SourceDao();val uri=dao.getSourceImages("collage:preserved").single().uri
        try{store.publish(doc.copy(layers=listOf(CollageLayer(uri="file:///missing-image.png"))));fail("must fail")}catch(_:Exception){}
        assertEquals(uri,dao.getSourceImages("collage:preserved").single().uri)
        assertEquals(doc,store.list().single())
    }
    @Test fun compositorRendersTheSelectedLayerPositionAndMirrorWithRealPixels(){
        val original=Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888)
        val imageCanvas=Canvas(original);val paint=Paint()
        paint.color=Color.RED;imageCanvas.drawRect(0f,0f,16f,32f,paint)
        paint.color=Color.BLUE;imageCanvas.drawRect(16f,0f,32f,32f,paint)
        val image=CollageLayer(uri="file:///test",width=1f,height=1f)
        val doc=CollageDocument(width=256,height=512,background=1,layers=listOf(image))
        val output=Bitmap.createBitmap(256,512,Bitmap.Config.ARGB_8888)
        CollageRenderer.draw(Canvas(output),doc,mapOf(image.uri to original),null)
        assertEquals(Color.RED,output.getPixel(16,144));assertEquals(Color.BLUE,output.getPixel(240,144))
        CollageRenderer.draw(Canvas(output),doc.copy(layers=listOf(image.copy(mirror=true))),mapOf(image.uri to original),null)
        assertEquals(Color.BLUE,output.getPixel(16,144));assertEquals(Color.RED,output.getPixel(240,144))
        assertEquals(Color.WHITE,output.getPixel(128,32))
        output.recycle();original.recycle()
    }
    @Test fun existingGalleryPickerIsPagedDeduplicatedAndTargetScoped()=runBlocking {
        val database=ShimmerDatabase.getInstance(context);val dao=database.p1SourceDao()
        dao.registerSource(dev.abdus.apps.shimmer.database.P1SourceEntity("picker","file:///picker","MULTIPLE_DOCUMENTS"))
        val images=(0 until 55).map { i->dev.abdus.apps.shimmer.database.P1ImageRecordEntity("image-$i","file:///image-$i.png","%03d.png".format(i),"$i.png",width=1,height=1,mediaType="IMAGE") }
        dao.commitScan("picker",images+dev.abdus.apps.shimmer.database.P1ImageRecordEntity("video","file:///video.mp4","movie.mp4","movie.mp4",width=1,height=1,mediaType="VIDEO"),"APP_OWNED","test")
        assertEquals(50,dao.collageImagePage(50,0).size);assertEquals(5,dao.collageImagePage(50,50).size)
        assertEquals("000.png",dao.collageImagePage(50,0).first().displayName)
        assertEquals(50,dao.collageMediaPage(50,0).size);assertEquals(6,dao.collageMediaPage(50,50).size)
        assertTrue(dao.collageMediaPage(50,50).any { it.mediaType == "VIDEO" })
        assertTrue(ShimmerDatabase.getInstance(context,WallpaperTarget.LOCK).p1SourceDao().collageImagePage(50,0).isEmpty())
        assertTrue(ShimmerDatabase.getInstance(context,WallpaperTarget.LOCK).p1SourceDao().collageMediaPage(50,0).isEmpty())
    }
    @Test fun unreadableProjectIsReportedAndItsFileRemains(){
        val store=CollageStore(context,WallpaperTarget.HOME)
        val broken=File(context.filesDir,"collages/HOME/projects/broken.json");broken.writeText("{")
        assertTrue(store.list().isEmpty());assertEquals(1,store.unreadableProjects);assertEquals("{",broken.readText())
    }
    @Test fun rearCollagePublicationUsesOnlyRearDatabaseAndCatalog()=runBlocking {
        val original=source();val store=CollageStore(context,WallpaperTarget.REAR)
        val doc=CollageDocument(id="rear-published",width=256,height=512,layers=listOf(CollageLayer(uri=Uri.fromFile(original).toString())))
        store.publish(doc)
        val rear=ShimmerDatabase.getInstance(context,WallpaperTarget.REAR).p1SourceDao()
        val home=ShimmerDatabase.getInstance(context,WallpaperTarget.HOME).p1SourceDao()
        assertEquals(1,rear.getSourceImages("collage:rear-published").size)
        assertTrue(home.getSourceImages("collage:rear-published").isEmpty())
        assertEquals(1,rear.getEnabledPlaybackImages().size)
    }

}
