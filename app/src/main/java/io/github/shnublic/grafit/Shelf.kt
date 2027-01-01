package io.github.shnublic.grafit

import java.io.*
import java.util.UUID
import java.util.concurrent.Executors
import java.util.zip.*

internal fun uid() = UUID.randomUUID().toString()
internal val disk = Executors.newSingleThreadExecutor()
internal data class Entry(
    val id:String = uid(), val book:String = "", val title:String,
    val folder:String = "", val star:Boolean = false, val trash:Boolean = false,
    val cover:Int = 0, val rule:Int = 0, val format:Int = 0,
    val width:Int = 1080, val height:Int = 1920, val density:Float = 3f,
    val stock:Int = 0, val source:String = "", val index:Int = -1,
    val order:Long = System.currentTimeMillis(), val modified:Long = order,
    val rev:String = uid(), val parents:Set<String> = emptySet(), val visible:Boolean=true
) {
    fun next() = copy(rev=uid(), modified=System.currentTimeMillis(), parents=parents+rev)
    fun write(out:DataOutputStream) = with(out) {
        require(parents.size<=100000)
        writeInt(0x47524601)
        listOf(id,book,title,folder,source,rev).forEach(::writeUTF)
        writeBoolean(star); writeBoolean(trash)
        listOf(cover,rule,format,width,height,stock,index).forEach(::writeInt)
        writeFloat(density); writeLong(order); writeLong(modified)
        writeInt(parents.size); parents.forEach(::writeUTF); writeBoolean(visible)
    }
}
internal fun DataInputStream.count(max:Int) = readInt().also { require(it in 0..max) }
private fun DataInputStream.key() = readUTF().also { require(uidPattern.matches(it)) }
internal val uidPattern = Regex("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")
internal fun DataInputStream.header():Entry {
    require(readInt()==0x47524601)
    val id=key(); val book=readUTF(); val title=readUTF(); val folder=readUTF()
    val source=readUTF(); val rev=key()
    require(listOf(book,source).all { it.isEmpty() || uidPattern.matches(it) })
    require(title.length<=256 && folder.length<=256)
    val star=readBoolean(); val trash=readBoolean()
    val cover=count(3); val rule=count(3); val format=count(2)
    val w=count(8192); val h=count(8192); val stock=count(2); val i=readInt()
    val d=readFloat()
    require(w>0 && h>0 && w*h<=18000000 && d in 0.75f..8f && i in -1..9999)
    return Entry(id,book,title,folder,star,trash,cover,rule,format,w,h,d,stock,source,i,
        readLong(),readLong(),rev,List(count(100000)){key()}.toSet(),readBoolean())
}
internal fun File.input() = DataInputStream(inputStream().buffered())
internal fun File.head() = input().use { it.header() }
internal fun File.atomic(body:(DataOutputStream)->Unit) {
    parentFile!!.mkdirs()
    val temp=File.createTempFile("new",null,parentFile)
    try {
        temp.outputStream().use { stream ->
            val out=DataOutputStream(stream.buffered())
            body(out); out.flush(); stream.fd.sync()
        }
        check(temp.renameTo(this))
    } finally { temp.delete() }
}
internal class Shelf(val root:File) {
    // Retain ancestry only for revisions that could have reached a peer.
    fun published(e:Entry)=File(root,e.id+".shared").let { it.exists() && it.readText()==e.rev }
    fun markShared(e:Entry)=File(root,e.id+".shared").atomic { it.writeBytes(e.rev) }
    fun file(id:String) = File(root,"$id.grf")
    fun thumb(id:String) = File(root,"$id.jpg")
    fun asset(id:String) = File(root,"$id.src")
    fun all() = root.listFiles().orEmpty().filter { it.extension=="grf" }.map { it.head() }
    fun pages(book:String) = all().filter { it.book==book && !it.trash }.sortedBy { it.order }
    fun put(e:Entry, body:((DataOutputStream)->Unit)?=null) {
        val dest=file(e.id)
        dest.atomic { out ->
            e.write(out)
            if(body!=null) body(out)
            else if(dest.exists()) dest.input().use { it.header(); it.copyTo(out) }
            else out.writeInt(0)
        }
    }
    fun change(e:Entry) {
        check(file(e.id).head().rev==e.rev)
        put(e.next())
    }
    fun backup(stream:OutputStream) {
        ZipOutputStream(stream.buffered()).use { z ->
            val rows=all()
            val files=rows.map { file(it.id) } + rows.map { it.source }.filter { it!="" }.distinct().map(::asset)
            for(f in files) {
                z.putNextEntry(ZipEntry(f.name))
                f.inputStream().use { it.copyTo(z) }; z.closeEntry()
            }
            z.putNextEntry(ZipEntry("Graphite.v1"))
            z.write(files.size.toString().toByteArray()); z.closeEntry()
        }
    }
    fun restore(stream:InputStream, validate:(File)->Unit) {
        val tmp=File(root,uid()); check(tmp.mkdirs())
        try {
            val stage=Shelf(tmp)
            var remaining=512L*1024*1024
            var total=-1
            ZipInputStream(stream.buffered()).use { z ->
                while(true) {
                    val name=z.nextEntry?.name ?: break
                    require(total==-1)
                    if(name=="Graphite.v1") { total=String(z.readNBytes(10)).toInt(); continue }
                    require(uidPattern.matches(name.substringBeforeLast('.')) && name.substringAfterLast('.') in listOf("src","grf"))
                    val f=File(tmp,name); require(!f.exists())
                    f.outputStream().use { out ->
                        val b=ByteArray(32768)
                        while(true) {
                            val n=z.read(b); if(n<0) break
                            remaining-=n; require(remaining>=0); out.write(b,0,n)
                        }
                    }
                }
            }
            require(tmp.listFiles()!!.size==total)
            val rows=stage.all()
            val ids=rows.associate { it.id to uid() }
            val sources=rows.map { it.source }.filter { it!="" }.associateWith { uid() }
            for(e in rows) {
                require(stage.file(e.id).head()==e && (e.book=="" || rows.any { it.id==e.book && it.book=="" }))
                if(e.source!="") require(stage.asset(e.source).isFile)
                validate(stage.file(e.id))
            }
            require(ids.size==rows.size && total==rows.size+sources.size)
            val ready=Shelf(File(tmp,"ready").apply { check(mkdir()) })
            val files=mutableListOf<File>()
            sources.forEach { (old,new)->
                val target=ready.asset(new)
                check(stage.asset(old).renameTo(target))
                files+=target
            }
            rows.sortedBy { it.book.isNotEmpty() }.forEach { e ->
                val fresh=e.copy(id=ids.getValue(e.id),book=ids[e.book].orEmpty(),source=sources[e.source].orEmpty(),
                    rev=uid(),parents=emptySet())
                files+=ready.file(fresh.id)
                ready.put(fresh) { out -> stage.file(e.id).input().use { it.header(); it.copyTo(out) } }
            }
            val installed=mutableListOf<File>()
            try {
                files.forEach { source->
                    val target=File(root,source.name)
                    check(!target.exists() && source.renameTo(target))
                    installed+=target
                }
            } catch(failure:Exception) {
                installed.forEach { it.delete() }
                throw failure
            }
        } finally { tmp.deleteRecursively() }
    }
}

