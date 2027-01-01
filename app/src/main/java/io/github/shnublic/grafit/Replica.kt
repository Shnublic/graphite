package io.github.shnublic.grafit

import java.io.*
import java.util.concurrent.ConcurrentHashMap

internal val activePages=ConcurrentHashMap.newKeySet<String>()
internal fun backgroundAllowed(connected:Boolean,automatic:Boolean,wifiOnly:Boolean,validated:Boolean,wifi:Boolean) =
    connected && automatic && validated && (!wifiOnly || wifi)

internal interface Remote {
    fun names():Set<String>
    fun fetch(name:String,out:OutputStream)
    fun send(name:String,file:File)
}
internal fun Entry.remoteName()="$id.$rev.grf"
internal fun Shelf.versions()=root.listFiles().orEmpty().filter { it.extension=="other" }
internal fun Shelf.resolve(other:File,choice:Int) {
    val r=other.head()
    val local=file(r.id).head()
    val keep=if(choice==1) r else local
    if(choice==2) {
        val copy=r.copy(id=uid(),title=r.title.take(240)+" (2)",rev=uid(),parents=emptySet(),trash=false)
        put(copy) { out->other.input().use { it.header();it.copyTo(out) } }
        if(r.book=="") pages(r.id).forEach { p->
            put(p.copy(id=uid(),book=copy.id,rev=uid(),parents=emptySet())) { out->
                file(p.id).input().use { it.header();it.copyTo(out) }
            }
        }
    }
    val merged=keep.copy(parents=local.parents+r.parents+local.rev+r.rev).next()
    if(choice==1) put(merged) { out->other.input().use { it.header();it.copyTo(out) } }
    else put(merged)
    thumb(r.id).delete()
    check(other.delete())
}

// Cloud revisions are immutable. Never update a remote file in place, even on a retry.
internal fun Shelf.exchange(remote:Remote,validate:(File)->Unit={},locked:((()->Unit)->Unit)={it()}):Boolean {
    val names=remote.names().toMutableSet()
    val tmp=File(root,uid());check(tmp.mkdirs())
    var complete=true
    try {
        val candidates=names.filter { it.endsWith(".grf") }.sorted()
        for(name in candidates) {
            val parts=name.split('.')
            if(parts.size!=3 || !uidPattern.matches(parts[0]) || !uidPattern.matches(parts[1])) continue
            val dest=file(parts[0])
            val other=File(root,parts[1]+".other")
            val local=if(dest.exists()) dest.head() else null
            if(local!=null && (parts[1]==local.rev || parts[1] in local.parents)) continue
            if(other.exists()) continue
            val temp=File(tmp,name)
            temp.atomic { remote.fetch(name,it) }
            val row=temp.head()
            require(row.remoteName()==name)
            if(row.source!="" && !asset(row.source).exists()) {
                val source=asset(row.source)
                source.atomic { remote.fetch(source.name,it) }
            }
            validate(temp)
            locked {
                val before=if(dest.exists()) dest.head() else null
                when {
                    before!=null && (row.rev==before.rev || row.rev in before.parents)->Unit
                    row.id in activePages->complete=false
                    before==null || before.rev in row.parents-> {
                        markShared(row);check(temp.renameTo(dest));thumb(row.id).delete()
                    }
                    else->check(temp.renameTo(other))
                }
            }
        }
        locked {
            val heads=all().associateBy { it.id }
            val versions=versions().associateWith { it.head() }
            for((f,v) in versions) if(heads[v.id]?.parents?.contains(v.rev)==true ||
                versions.values.any { it.id==v.id && v.rev in it.parents }) f.delete()
        }
        for(row in all()) {
            if(row.source!="") {
                val src=asset(row.source)
                if(names.add(src.name)) remote.send(src.name,src)
            }
            val name=row.remoteName()
            if(name !in names) {
                val frozen=File(tmp,name)
                locked {
                    if(file(row.id).head().rev==row.rev) { markShared(row);file(row.id).copyTo(frozen,true) }
                    else complete=false
                }
                if(frozen.exists()) remote.send(name,frozen)
            }
        }
        return complete && versions().isEmpty()
    } finally { tmp.deleteRecursively() }
}

