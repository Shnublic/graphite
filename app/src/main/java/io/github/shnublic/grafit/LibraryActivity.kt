package io.github.shnublic.grafit

import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.*
import android.os.Bundle
import android.view.*
import android.widget.*
import android.window.OnBackInvokedDispatcher
import java.io.*
import java.util.concurrent.Executors

internal fun Context.handwriting()=Typeface.create(Typeface.createFromAsset(assets,"Caveat.ttf"),600,false)
internal const val MOCHA=0xff3a3028.toInt()
internal const val PAPER=0xffe7d7b5.toInt()
internal fun Context.round(color:Int, selected:Boolean=false)=GradientDrawable().apply {
    setColor(color); cornerRadius=px(6).toFloat()
    if(selected) setStroke(px(2),AMBER)
}
internal fun Context.stack(horizontal:Boolean=false) = LinearLayout(this).apply {
    orientation=if(horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
    gravity=if(horizontal) Gravity.CENTER_VERTICAL else Gravity.NO_GRAVITY
}
internal fun LinearLayout.fill(child:View,h:Int=-2) = addView(child,LinearLayout.LayoutParams(0,h,1f))
internal fun Context.label(value:String,size:Int=16) = TextView(this).apply {
    text=value; textSize=size.toFloat(); setTextColor(IVORY)
    setPadding(px(4),px(9),px(4),px(9))
}
internal fun Context.action(value:String, tap:()->Unit) = control(value).apply {
    background=RippleDrawable(android.content.res.ColorStateList.valueOf(0x44ffffff),round(AMBER),null); setTextColor(GRAPHITE); textSize=17f;setSingleLine(false);minHeight=px(54);typeface=Typeface.DEFAULT_BOLD
    setOnClickListener { tap() }
}
internal fun Context.toast(value:String) = Toast.makeText(this,value,Toast.LENGTH_LONG).show()
internal fun Activity.frame():LinearLayout {
    val root=stack().apply {
        background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(0xff332b25.toInt(),GRAPHITE,0xff211e1b.toInt()))
        setOnApplyWindowInsetsListener { _,i ->
            val s=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            setPadding(px(16)+s.left,s.top,px(16)+s.right,px(14)+s.bottom); i
        }
    }
    setContentView(root)
    return root
}
internal fun Context.options(v:View,items:List<Pair<String,()->Unit>>) {
    PopupMenu(this,v).apply {
        items.forEach { (text,fn)->menu.add(text).setOnMenuItemClickListener { fn();true } }
        show()
    }
}
internal fun Activity.ask(title:String,value:String,accept:(String)->Unit) {
    val input=EditText(this).apply { setSingleLine();minimumHeight=px(50);setText(value); selectAll() }
    AlertDialog.Builder(this).setTitle(title).setView(input).setNegativeButton(android.R.string.cancel,null)
        .setPositiveButton(android.R.string.ok) { _,_->accept(input.text.toString().trim().take(100)) }.show()
}
internal fun Context.newPage(book:Entry,title:String):Entry {
    val m=resources.displayMetrics
    val width=when(book.format){1->1240;2->1754;else->m.widthPixels.coerceIn(320,2160)}
    val height=when(book.format){1->1754;2->2480;else->(m.heightPixels-px(150)).coerceIn(400,4096)}
    return Entry(book=book.id,title=title,rule=book.rule,format=book.format,width=width,height=height,density=m.density)
}
private val covers=intArrayOf(0xffbc8b5d.toInt(),0xff46413d.toInt(),PAPER,0xff79714e.toInt())
private class Cover(ctx:Context,val tone:Int,val template:Int=-1):View(ctx) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val rng=java.util.Random(23)
    override fun onDraw(c:Canvas) {
        val w=width.toFloat(); val h=height.toFloat()
        paint.color=if(template<0) covers[tone] else PAPER
        c.drawRoundRect(0f,0f,w,h,context.px(10).toFloat(),context.px(10).toFloat(),paint)
        rng.setSeed(23)
        repeat((w*h/25).toInt().coerceAtMost(18000)) {
            paint.color=if(rng.nextBoolean()) 0x28000000 else 0x26ffffff
            val x=rng.nextFloat()*w; val y=rng.nextFloat()*h
            c.drawLine(x,y,x+3f,y+1f,paint)
        }
        if(template>=0) {
            val gap=context.px(9).toFloat()
            paint.color=0x69523926
            paint.strokeWidth=gap/18
            var y=gap
            while(y<h) {
                if(template==1 || template==2) c.drawLine(0f,y,w,y,paint)
                if(template==3) {
                    var x=gap
                    while(x<w) { c.drawCircle(x,y,gap*.095f,paint);x+=gap }
                }
                y+=gap
            }
            if(template==2) {
                var x=gap
                while(x<w) { c.drawLine(x,0f,x,h,paint);x+=gap }
            }
        } else {
            paint.color=0x98231408.toInt(); c.drawRect(w*.84f,0f,w*.90f,h,paint)
            paint.color=0x33fff4dd; c.drawRect(w*.85f,0f,w*.86f,h,paint)
            paint.color=0x52231408; c.drawRect(w*.05f,0f,w*.065f,h,paint)
        }
    }
}
class LibraryActivity:Activity() {
    private val script by lazy { handwriting() }
    private val images=Executors.newSingleThreadExecutor()
    private var book=""
    private var folder=""
    private var query=""
    private var fav=false
    private var trash=false
    private var sort=0
    @Volatile private var generation=0
    private var rows=listOf<Entry>()
    private val current get()=rows.find { it.id==book }
    private val home get()=tr("My notebooks","Мои блокноты")
    private val newBook get()=tr("New notebook","Новый блокнот")
    private val name get()=tr("Name","Название")
    private val search get()=tr("Search","Поиск")
    private val bin get()=tr("Trash","Корзина")
    private val favorites get()=tr("Favorites","Избранное")
    private val folders get()=tr("Folders","Папки")
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        if(!settings.getBoolean("local18",false)) {
            getSystemService(android.app.job.JobScheduler::class.java)?.cancel(17)
            settings.edit().putBoolean("connected",false).putBoolean("auto",false).putBoolean("local18",true).apply()
        }
        book=state?.getString("book").orEmpty()
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            if(query!="") {query="";show()} else if(book!="" || fav || trash || folder!="") reset() else finish()
        }
        if(intent.action=="io.github.shnublic.grafit.QUICK" && state==null)
            startActivity(Intent(this,MainActivity::class.java).putExtra("quick",true))
    }
    override fun onSaveInstanceState(out:Bundle) { out.putString("book",book);super.onSaveInstanceState(out) }
    override fun onResume() { super.onResume(); reload() }
    override fun onDestroy() { images.shutdownNow(); super.onDestroy() }
    private fun reset() { book="";query="";fav=false;trash=false;folder="";reload() }
    private fun reload(task:(()->Unit)?=null) {
        val ticket=++generation
        frame().addView(ProgressBar(this))
        disk.execute {
            val result=runCatching { task?.invoke(); shelf.all() }
            runOnUiThread {
                if((ticket!=generation && result.isSuccess) || isDestroyed) return@runOnUiThread
                result.onSuccess { rows=it; if(current==null || current?.trash==true) book=""; show() }
                    .onFailure { frame().apply {
                        addView(heading(tr("Could not complete the operation","Не удалось завершить операцию")))
                        addView(label(tr("Check file access and free space.","Проверьте доступ к файлу и свободное место.")))
                        addView(action(tr("Reload library","Обновить библиотеку")) { reload() })
                    } }
            }
        }
    }
    private fun open(e:Entry) {
        when {
            e.trash -> edit(e,window.decorView)
            e.book=="" -> { book=e.id;query="";show() }
            else -> startActivity(Intent(this,MainActivity::class.java).putExtra("page",e.id))
        }
    }
    private fun edit(e:Entry,anchor:View) {
        val items=mutableListOf<Pair<String,()->Unit>>()
        fun change(next:Entry) = reload { shelf.change(next) }
        if(e.trash) {
            AlertDialog.Builder(this).setTitle(e.title).setPositiveButton(tr("Restore","Восстановить")) { _,_->change(e.copy(trash=false)) }
                .setNegativeButton(android.R.string.cancel,null).show(); return
        }
        items+=tr("Rename","Переименовать") to { ask(name,e.title) { if(it!="") change(e.copy(title=it)) } }
        if(e.book=="") {
            items+=(if(e.star) "− " else "+ ")+favorites to { change(e.copy(star=!e.star)) }
            items+=folders to { ask(tr("Move to folder · empty for home","Папка · пусто для главной"),e.folder) { change(e.copy(folder=it)) } }
        } else {
            items+=tr("Move to notebook","Переместить в блокнот") to {
                val books=rows.filter { it.book=="" && !it.trash }
                AlertDialog.Builder(this).setItems(books.map { it.title }.toTypedArray()) { _,i->change(e.copy(book=books[i].id)) }.show()
            }
            items+=tr("Move to front","В начало") to { change(e.copy(order=rows.filter { it.book==book }.minOf { it.order }-1)) }
        }
        items+=tr("Delete","Удалить") to {
            AlertDialog.Builder(this).setTitle(tr("Move to trash?","Переместить в корзину?")).setMessage(e.title)
                .setPositiveButton(android.R.string.ok) { _,_->change(e.copy(trash=true)) }.setNegativeButton(android.R.string.cancel,null).show()
        }
        options(anchor,items)
    }
    private fun card(e:Entry,hero:Boolean=false):View {
        val isBook=e.book==""
        val children=if(isBook) rows.filter { it.book==e.id && !it.trash } else emptyList()
        val screen=FrameLayout(this)
        screen.elevation=px(3).toFloat()
        screen.background=round(PAPER); screen.clipToOutline=true
        if(isBook) screen.addView(Cover(this,e.cover))
        val page=if(isBook) children.maxByOrNull { it.modified } else e
        if(!isBook) screen.addView(Cover(this,0,e.rule))
        if(page!=null) {
            val view=ImageView(this).apply { scaleType=if(hero) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER }
            if(isBook) { view.alpha=.74f; view.setPadding(px(10),px(6),px(30),px(50)) }
            else view.setPadding(0,0,0,px(28))
            screen.addView(view)
            val ticket=generation
            images.execute {
                if(ticket!=generation || isDestroyed) return@execute
                val f=shelf.thumb(page.id)
                val b=if(f.exists()) BitmapFactory.decodeFile(f.path) else null
                if(b==null && page.book!="" && runCatching { shelf.file(page.id).input().use { it.header(); it.readInt()>0 } || page.source!="" }.getOrDefault(false)) runCatching { shelf.preview(page,imageOf(page)); val img=BitmapFactory.decodeFile(f.path);runOnUiThread { view.setImageBitmap(img) } }
                if(b!=null) runOnUiThread { view.setImageBitmap(b) }
            }
        }
        val title=(if(hero) rows.find { it.id==e.book }?.title.orEmpty()+"   ·   " else "")+e.title+(if(isBook) "\n"+children.size+tr(" pp."," стр.") else "")
        val text=label(title,if(hero)23 else 21).apply {
            val end=title.indexOf('\n').let { if(it<0) title.length else it }
            text=android.text.SpannableString(title).apply {
                setSpan(android.text.style.TypefaceSpan(script),0,end,0)
                if(isBook) setSpan(android.text.style.RelativeSizeSpan(.67f),end,title.length,0)
            }
            maxLines=if(isBook)2 else 1; ellipsize=android.text.TextUtils.TruncateAt.END
            setPadding(px(13),px(4),px(20),px(8))
            setTextColor(if(isBook && e.cover in listOf(1,3)) IVORY else GRAPHITE)
            if(!isBook) setBackgroundColor(0xe6e7d7b5.toInt())
            else if(e.cover==1 || e.cover==3) setBackgroundColor(0x55302419)
            else setBackgroundColor(0x54fff1cf)
            typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        }
        screen.addView(text,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        screen.setOnClickListener { open(e) };screen.setOnLongClickListener { edit(e,it);true }
        screen.isFocusable=true
        screen.contentDescription=title
        screen.foreground=RippleDrawable(android.content.res.ColorStateList.valueOf(0x44ffffff),null,null)
        if(e.star) screen.addView(ImageView(this).apply {
            setImageResource(R.drawable.favorite);background=round(MOCHA);setPadding(px(5),px(5),px(5),px(5))
            contentDescription=favorites
        },FrameLayout.LayoutParams(px(32),px(32),Gravity.TOP or Gravity.END))
        if(e.id==settings.getString("last","") && !hero) screen.foreground=round(Color.TRANSPARENT,true)
        return screen
    }
    private fun show() {
        val root=frame()
        val bar=stack(true)
        val main=book=="" && query=="" && !trash && !fav && folder==""
        if(!main) bar.addView(button(R.drawable.nav_back,tr("Back","Назад")){ if(query!=""){query="";show()} else reset() })
        bar.fill(label(getString(R.string.app_name),19).apply { setTextColor(AMBER) })
        bar.addView(button(R.drawable.search,search){ask(search,query){query=it;show()} })
        if(main) bar.addView(button(R.drawable.settings_icon,tr("Settings","Настройки")){
            preferencesPage(rows.count { it.book=="" && !it.trash },::picker)
        })
        bar.addView(button(R.drawable.hb_more,getString(R.string.menu_label)){}.apply {
            setOnClickListener { v ->
                val opts=mutableListOf<Pair<String,()->Unit>>()
                opts+=tr("Sort","Сортировка") to {
                    AlertDialog.Builder(this@LibraryActivity).setItems(arrayOf(tr("Page order","По порядку"),tr("Newest","Сначала новые"),name)) { _,i->sort=i;show() }.show()
                }
                if(book=="") {
                    opts+=favorites to { fav=true;trash=false;folder="";show() }
                    opts+=folders to {
                        val dirs=rows.map { it.folder }.filter { it!="" }.distinct()
                        if(dirs.isEmpty()) toast(tr("Hold a notebook to set a folder","Удерживайте блокнот для выбора папки"))
                        else AlertDialog.Builder(this@LibraryActivity).setItems(dirs.toTypedArray()) { _,i->folder=dirs[i];fav=false;trash=false;show() }.show()
                    }
                    opts+=bin to { trash=true;folder="";fav=false;show() }
                } else {
                    opts+=tr("Notebook settings","Настройки блокнота") to { current?.let { edit(it,v) } }
                }
                opts+=tr("Local backup","Резервная копия") to { picker(3) }
                opts+=tr("Import as copies","Импортировать копии") to { picker(4) }
                options(v,opts)
            }
        })
        root.addView(bar)
        val body=stack()
        root.addView(ScrollView(this).apply { addView(body) },LinearLayout.LayoutParams(-1,0,1f))
        val pages=rows.filter { !it.trash && it.book!="" }
        body.addView(label(when {
            query!=""->search+" · "+query
            trash->bin
            current!=null->current!!.title
            fav->favorites
            folder!=""->folder
            else->home
        },26).apply {
            typeface=if(current!=null && query.isEmpty()) script else Typeface.create("sans-serif-medium",Typeface.NORMAL)
        })
        fun pair(first:View,second:View) {
            val row=stack(!narrow())
            if(narrow()) { row.addView(first);row.addView(Space(this),1,px(5));row.addView(second) }
            else { row.fill(first);row.addView(Space(this),px(8),1);row.fill(second) }
            body.addView(row)
        }
        if(main && rows.any { it.book=="" && !it.trash }) pair(
            line(favorites,R.drawable.favorite){fav=true;show()},
            line(folders,R.drawable.folder){
                val dirs=rows.filter { !it.trash && it.book=="" }.map { it.folder }.filter { it.isNotBlank() }.distinct().sorted()
                if(dirs.isEmpty()) toast(tr("Hold a notebook to assign a folder","Удерживайте блокнот для выбора папки"))
                else AlertDialog.Builder(this).setTitle(folders).setItems(dirs.toTypedArray()){_,i->folder=dirs[i];show()}.show()
            })
        if(book!="") pair(line(tr("Import","Импорт"),R.drawable.inbox){picker(1)},line(tr("Export PDF","Экспорт PDF"),R.drawable.outbox){picker(2)})
        if(main) pages.find { p->p.id==settings.getString("last","") && rows.any { it.id==p.book && !it.trash } }?.let {
            body.addView(heading(tr("Continue","Продолжить")).apply { typeface=script;textSize=25f });body.addView(card(it,true),-1,px(164))
        }
        val available=rows.filter { it.book=="" && !it.trash }.map { it.id }.toSet()
        val list=rows.filter { e->
            val inScope=e.book==book || (book=="" && query!="" && e.book in available)
            (if(trash) e.trash else !e.trash && inScope && (!fav || e.star) && (folder=="" || folder==e.folder)) && e.title.contains(query,true)
        }
            .sortedWith(when(sort){1->compareByDescending { it.modified };2->compareBy { it.title.lowercase() };else->compareBy { it.order }})
        if(list.isEmpty()) {
            body.addView(Space(this),1,px(18))
            body.addView(stack().apply {
                background=round(MOCHA)
                gravity=Gravity.CENTER_HORIZONTAL
                setPadding(px(12),px(24),px(12),px(20))
                addView(ImageView(context).apply { setImageResource(R.drawable.book_art);setColorFilter(AMBER) },px(110),px(110))
                addView(heading(if(main) tr("First notebook","Первый блокнот") else if(query!="") tr("No results","Ничего не найдено") else tr("Nothing here yet","Здесь пока пусто")).apply { gravity=Gravity.CENTER })
                addView(label(when {
                    main->tr("Choose a cover and paper to get started.","Выберите обложку и бумагу для первых записей.")
                    query!=""->tr("Try another name.","Попробуйте другое название.")
                    book!=""->tr("Add a sheet or import a document.","Добавьте лист или импортируйте документ.")
                    trash->tr("Deleted items appear here.","Здесь появятся удалённые записи.")
                    else->tr("Hold a cover to organize notebooks.","Удерживайте обложку, чтобы изменить блокнот.")
                }).apply { gravity=Gravity.CENTER })
            })
        }
        val columns=gridWidth(resources.configuration.screenWidthDp,resources.configuration.fontScale)
        for(group in list.chunked(columns)) {
            val row=stack(true);row.setPadding(0,px(12),0,0)
            repeat(columns) { i->
                if(i>0) row.addView(Space(this),px(12),1)
                row.fill(group.getOrNull(i)?.let { card(it) } ?: Space(this),px(if(book=="")156 else 194))
            }
            body.addView(row)
        }
        if(!trash) root.addView(action(if(book=="")newBook else tr("New page","Новый лист")) {
            val b=current
            if(b==null) createBook() else {
                val page=newPage(b,tr("Page ","Лист ")+(rows.count { it.book==book }+1))
                reload { shelf.put(page);runOnUiThread { open(page) } }
            }
        })
    }
    private fun createBook() {
        val body=stack();body.setPadding(0,0,0,px(16))
        val title=EditText(this).apply { setSingleLine();minimumHeight=px(50);setText(tr("My notebook","Мой блокнот"));selectAll() }
        body.addView(label(name));body.addView(title)
        val choices=IntArray(3)
        fun choicesRow(k:Int,caption:String,items:List<String>) {
            body.addView(heading(caption))
            val tiles=mutableListOf<View>()
            fun select(i:Int) {
                choices[k]=i
                tiles.forEachIndexed { j,v->
                    v.isSelected=i==j
                    v.background=round(if(i==j)0x664f3924 else 0x22251808,i==j)
                }
            }
            val columns=if(narrow() && k!=2) 2 else items.size
            items.indices.toList().chunked(columns).forEach { group->
                val row=stack(true)
                row.setPadding(0,0,0,px(6))
                group.forEach { i->
                    if(i!=group.first()) row.addView(Space(this),px(4),1)
                    val item=stack()
                    item.minimumHeight=px(50)
                    item.gravity=Gravity.CENTER
                    item.setPadding(px(4),px(4),px(4),px(4))
                    if(k<2) item.addView(Cover(this,i,if(k==0)-1 else i),-1,px(96))
                    item.addView(label(items[i],14).apply {gravity=Gravity.CENTER;setPadding(0,px(6),0,px(6))})
                    item.contentDescription=items[i]
                    item.isFocusable=true;item.setOnClickListener { select(i) }
                    tiles+=item;row.fill(item)
                }
                body.addView(row)
            }
            select(0)
        }
        choicesRow(0,tr("Cover","Обложка"),tr("Kraft Charcoal Cream Olive","Крафт Уголь Крем Олива").split(" "))
        choicesRow(1,tr("Paper template","Шаблон листа"),tr("Blank Ruled Grid Dots","Чистая Линейка Клетка Точки").split(" "))
        choicesRow(2,tr("Format","Формат"),listOf(tr("Screen","Экран"),"A5","A4"))
        form(newBook,body,tr("Create","Создать")) { dialog->
            val t=title.text.toString().trim().take(100)
            if(t.isEmpty()) title.error=name else {
                val e=Entry(title=t,cover=choices[0],rule=choices[1],format=choices[2],folder=folder,star=fav)
                dialog.dismiss();book=e.id;fav=false;folder="";query="";reload { shelf.put(e) }
            }
        }
    }
    private fun picker(code:Int) {
        val pick=code==1 || code==4
        val intent=Intent(if(pick) Intent.ACTION_OPEN_DOCUMENT else Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        intent.type=when(code){1->"*/*";2->"application/pdf";else->"application/zip"}
        if(code==1) intent.putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("image/*","application/pdf"))
        if(!pick) intent.putExtra(Intent.EXTRA_TITLE,if(code==2)"Graphite.pdf" else "Graphite.zip")
        startActivityForResult(intent,code)
    }
    override fun onActivityResult(code:Int,result:Int,data:Intent?) {
        super.onActivityResult(code,result,data)
        val uri=data?.data ?: return
        if(result!=RESULT_OK) return
        val parent=current
        reload() {
            when(code) {
                1-> {
                    val b=checkNotNull(parent); val id=uid()
                    val file=shelf.asset(id)
                    contentResolver.openInputStream(uri)!!.use { input->file.atomic { input.copyTo(it) } }
                    val start=System.currentTimeMillis()
                    fun add(w:Int,h:Int,index:Int):Entry {
                        val scale=exportScale(w,h)
                        return newPage(b,if(index<0)tr("Photo","Фото") else "PDF · "+(index+1)).copy(
                            source=id,index=index,width=maxOf(1,(w*scale).toInt()),height=maxOf(1,(h*scale).toInt()),rule=0,format=0,order=start+index)
                    }
                    val pages=if(file.inputStream().use { String(it.readNBytes(5)) }=="%PDF-")
                        file.pdf().use { pdf -> require(pdf.pageCount in 1..10000);List(pdf.pageCount) { i->pdf.openPage(i).use { add(it.width*3,it.height*3,i) } } }
                        else file.photo().let { listOf(add(it.width,it.height,-1)).also { _->it.recycle() } }
                    pages.forEach { shelf.put(it) }
                    pages.forEach { e->shelf.preview(e,shelf.ground(e)!!) }
                }
                2,3->contentResolver.openOutputStream(uri,"wt")!!.use { if(code==2) exportBook(shelf.pages(parent!!.id),it) else shelf.backup(it) }
                4->contentResolver.openInputStream(uri)!!.use { input->shelf.restore(input) { f->
                    val e=f.head()
                    if(e.book!="") imageOf(e,Shelf(f.parentFile!!)).recycle()
                } }
            }
            runOnUiThread { toast(tr("Done","Готово")) }
        }
    }
}

