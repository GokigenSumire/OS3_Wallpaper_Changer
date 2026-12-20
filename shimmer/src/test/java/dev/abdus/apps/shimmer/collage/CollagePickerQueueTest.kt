package dev.abdus.apps.shimmer.collage

import dev.abdus.apps.shimmer.database.P1ImageRecordEntity
import dev.abdus.apps.shimmer.database.P1PlaybackImage
import dev.abdus.apps.shimmer.ui.playback.*
import org.junit.Assert.*
import org.junit.Test

class CollagePickerQueueTest {
    private fun record(id:String) = P1ImageRecordEntity(id,"file:///$id.jpg","$id.jpg","nested/$id.jpg")
    private fun link(id:String,source:String,order:Long) = P1PlaybackImage(id,"file:///$id.jpg","$id.jpg","nested/$id.jpg",source,order,0,"DIRECTORY","file:///$source")
    @Test fun realQueueProjectionPreservesSourceDirectoryHierarchyAndDeduplicatesOverlappingSources() {
        val model=CollagePickerQueue.model(listOf(record("a"),record("b")),listOf(link("a","first",0),link("a","overlap",1),link("b","second",2)))
        assertEquals(2,model.size);assertEquals(2,model.groupCount)
        assertEquals(listOf("first","second"),model.blocks.map{it.group.sourceId})
        var view=QueueViewState()
        repeat(5) { buildQueueRows(model,view).filterIsInstance<QueueRow.Level>().filterNot{it.expanded}.forEach{view=view.toggle(it.levelKey)} }
        val rows=buildQueueRows(model,view)
        assertEquals(2,rows.filterIsInstance<QueueRow.GroupHeader>().size)
        assertEquals(listOf("file:///a.jpg","file:///b.jpg"),rows.filterIsInstance<QueueRow.Image>().map{it.item.id})
        assertNull(model.currentId);assertFalse(model.manual)
    }
    @Test fun projectionCannotLeakLinksFromOutsideTheBoundedPageOrCreateOrphanRows() {
        val model=CollagePickerQueue.model(listOf(record("a")),listOf(link("a","first",0),link("outside","second",1)))
        assertEquals(listOf("file:///a.jpg"),model.ordered.map{it.id})
        assertEquals(0,CollagePickerQueue.model(listOf(record("orphan")),emptyList()).size)
    }
}
