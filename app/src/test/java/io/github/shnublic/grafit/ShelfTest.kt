package io.github.shnublic.grafit
import java.io.*
import java.util.zip.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class ShelfTest {
    @get:Rule val folder=TemporaryFolder()
    private fun shelf()=Shelf(folder.newFolder())
    private class Memory:Remote {
        val files=mutableMapOf<String,ByteArray>()
        var transfers=0
        override fun names()=files.keys
        override fun fetch(name:String,out:OutputStream){transfers++;out.write(files.getValue(name))}
        override fun send(name:String,file:File){transfers++;check(name !in files);files[name]=file.readBytes()}
    }
    private val book=Entry(title="Планы",folder="Работа",rule=3,cover=2)
    private val page=Entry(title="Notes",book=book.id,width=1240,height=1754)
    @Test fun switchReopenAndMove() {
        val s=shelf()
        s.put(book);s.put(page)
        val second=page.copy(id=uid(),order=page.order+1)
        s.put(second)
        s.change(second.copy(order=page.order-1))
        val loaded=Shelf(s.root).pages(book.id)
        assertEquals(second.id,loaded.first().id)
        assertEquals(page,loaded.last())
        s.change(page.copy(trash=true));assertEquals(1,s.pages(book.id).size)
        s.change(s.file(page.id).head().copy(trash=false));assertEquals(2,s.pages(book.id).size)
    }
    @Test fun interruptedWriteKeepsPrevious() {
        val s=shelf();s.put(page)
        assertThrows(IOException::class.java){ s.put(page.next()){it.writeInt(5);throw IOException()} }
        assertEquals(page,s.file(page.id).head())
    }
    @Test fun importRetainsOriginalAndRelinksSource() {
        val s=shelf();val id=uid()
        s.put(book);s.put(page.copy(source=id));s.asset(id).writeText("photo")
        val zip=ByteArrayOutputStream();s.backup(zip);s.restore(zip.toByteArray().inputStream()){}
        val copy=s.all().single { it.book!="" && it.id!=page.id }
        assertNotEquals(book.id,copy.book);assertNotEquals(id,copy.source)
        assertEquals("photo",s.asset(copy.source).readText());assertEquals(4,s.all().size)
    }
    @Test fun rejectTraversalAndTruncation() {
        val s=shelf();s.put(book)
        for(name in listOf("../bad.src",uid()+".grf")) {
            val zip=ByteArrayOutputStream()
            ZipOutputStream(zip).use { it.putNextEntry(ZipEntry(name));it.write(1) }
            assertThrows(IllegalArgumentException::class.java) {s.restore(zip.toByteArray().inputStream()){}}
            assertEquals(listOf(book),s.all())
        }
    }
    @Test fun backgroundIncrementalAndOpenPageGate() {
        val a=shelf();val b=shelf();val remote=Memory()
        a.put(book);a.put(page);assertTrue(a.exchange(remote));assertTrue(b.exchange(remote))
        remote.transfers=0;assertTrue(b.exchange(remote));assertEquals(0,remote.transfers)
        a.change(page.copy(title="New"));a.exchange(remote);assertEquals(1,remote.transfers)
        activePages.add(page.id)
        try { assertFalse(b.exchange(remote));assertEquals(page,b.file(page.id).head()) }
        finally { activePages.remove(page.id) }
        assertTrue(b.exchange(remote));assertEquals("New",b.file(page.id).head().title)
    }
    @Test fun concurrentAndResolve() {
        for(choice in 0..2) {
            val a=shelf();val b=shelf();val remote=Memory()
            a.put(book);a.put(page);a.exchange(remote);b.exchange(remote)
            a.put(page.copy(title="One").next()) { it.writeUTF("A") }
            b.put(page.copy(title="Two").next()) { it.writeUTF("B") }
            a.exchange(remote)
            assertFalse(b.exchange(remote))
            b.resolve(b.versions().single(),choice)
            assertTrue(b.exchange(remote));assertTrue(a.exchange(remote))
            val values=a.pages(book.id).map { e->a.file(e.id).input().use { it.header();it.readUTF() } }.sorted()
            assertEquals(listOf(listOf("B"),listOf("A"),listOf("A","B"))[choice],values)
        }
    }
    @Test fun backgroundRequirements() {
        assertFalse(backgroundAllowed(false,true,false,true,true))
        assertFalse(backgroundAllowed(true,false,false,true,true))
        assertFalse(backgroundAllowed(true,true,true,true,false))
        assertFalse(backgroundAllowed(true,true,false,false,true))
        assertTrue(backgroundAllowed(true,true,false,true,false))
        assertTrue(backgroundAllowed(true,true,true,true,true))
    }
    @Test fun interruptedRemoteTransferCannotPublishPartialDocument() {
        val a=shelf();val b=shelf();val remote=Memory()
        a.put(book);a.put(page);a.exchange(remote);b.exchange(remote)
        val newer=page.next();a.put(newer);a.exchange(remote)
        val broken=object:Remote by remote {
            override fun fetch(name:String,out:OutputStream){out.write(3);throw IOException()}
        }
        assertThrows(IOException::class.java){b.exchange(broken)}
        assertEquals(page,b.file(page.id).head())
        assertTrue(b.exchange(remote));assertEquals(newer,b.file(page.id).head())
        assertTrue(b.published(newer))
    }
}
