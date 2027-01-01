package io.github.shnublic.grafit

import java.io.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class LocalReleaseTest {
    @get:Rule val folder=TemporaryFolder()
    private val b=Entry(title="Книга")
    private val p=Entry(book=b.id,title="A")
    private fun library()=Shelf(folder.newFolder()).apply { put(b);put(p) }
    @Test fun v1Rename() {
        val s=library()
        s.put(p){it.writeInt(124)}
        s.change(p.copy(title="B"))
        s.file(p.id).input().use { assertEquals("B",it.header().title);assertEquals(124,it.readInt()) }
    }
    @Test fun failedValidationIsLocal() {
        val s=library()
        val data=ByteArrayOutputStream().also { s.backup(it) }
        assertThrows(IOException::class.java) { s.restore(data.toByteArray().inputStream()){ if(it.head().book!="") throw IOException() } }
        assertEquals(setOf(b,p),s.all().toSet())
    }
    @Test fun repeatRestoreKeepsTrash() {
        val s=library()
        s.change(p.copy(trash=true))
        val data=ByteArrayOutputStream().also { s.backup(it) }
        repeat(2){ s.restore(data.toByteArray().inputStream()){} }
        assertEquals(6,s.all().map { it.id }.distinct().size)
        assertEquals(3,s.all().count { it.trash })
    }
    @Test fun keepsImportedSource() {
        val s=library()
        val key=uid()
        s.asset(key).writeText("fixture")
        s.put(p.copy(source=key))
        val data=ByteArrayOutputStream().also { s.backup(it) }
        s.restore(data.toByteArray().inputStream()){}
        val copy=s.all().single { it.source!="" && it.source!=key }
        assertEquals("fixture",s.asset(copy.source).readText())
    }
    @Test fun phoneGrid() { assertEquals(2,gridWidth(360,1f));assertEquals(1,gridWidth(320,1.35f)) }
    @Test fun tabletGrid() { assertEquals(5,gridWidth(1200,1f));assertEquals(4,gridWidth(760,1f)) }
}
