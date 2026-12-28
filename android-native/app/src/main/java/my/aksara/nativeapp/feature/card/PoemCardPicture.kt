package my.aksara.nativeapp.feature.card

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.util.ArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.R
import my.aksara.nativeapp.feature.library.PoemCoverDesign
import my.aksara.nativeapp.feature.library.PoemMotif
import my.aksara.nativeapp.feature.library.drawEditorialMotif
import my.aksara.nativeapp.feature.library.drawPoemSky
import my.aksara.nativeapp.feature.library.poemCover
import my.aksara.nativeapp.feature.studio.StudioGateway

/** Every card of one set, already divided and set in one type size. */
internal data class CardSet(val content:CardContent,val background:CardBackground,val shape:CardShape,val stanza:Int?,val pages:List<String>,val textSize:Float,val more:Boolean)

/** One renderer for the preview, the saved picture and the shared one, so all three are the same card. */
internal object PoemCardPicture {
    private const val LINE=1.5f
    private const val LIGHT=0xFFF7F0E6.toInt()
    private const val DARK=0xFF2B231C.toInt()

    /** The area for the words and the line under them. */
    private fun area(background:CardBackground,shape:CardShape)=when(background){
        CardBackground.PAINTING->if(shape==CardShape.STORY)RectF(96f,640f,984f,1620f) else RectF(96f,330f,984f,1000f)
        CardBackground.KITTENS->if(shape==CardShape.STORY)RectF(96f,200f,984f,1190f) else RectF(84f,84f,760f,996f)
        CardBackground.MIST->if(shape==CardShape.STORY)RectF(104f,260f,976f,1600f) else RectF(96f,96f,984f,984f)
    }
    private fun paint(content:CardContent,background:CardBackground,size:Float)=TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply{
        typeface=content.face?:Typeface.SERIF;textSize=size;color=if(background==CardBackground.KITTENS)DARK else LIGHT
    }
    private fun layout(text:String,paint:TextPaint,width:Int,background:CardBackground,spacing:Float=LINE)=
        StaticLayout.Builder.obtain(text,0,text.length,paint,width).setIncludePad(false).setLineSpacing(0f,spacing)
            .setAlignment(if(background==CardBackground.PAINTING)Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY).build()
    private fun footer(content:CardContent,background:CardBackground,width:Int):StaticLayout? {
        val text=listOf(content.title,content.credit).filter{it.isNotBlank()}.joinToString("\n").take(240)
        if(text.isEmpty())return null
        val paint=paint(content,background,30f).apply{typeface=Typeface.create(Typeface.SERIF,Typeface.ITALIC);alpha=225}
        return layout(text,paint,width,background,1.3f)
    }

    /** Blocking: call off the main thread. */
    fun compose(content:CardContent,background:CardBackground,shape:CardShape,stanza:Int?):CardSet {
        val area=area(background,shape);val width=area.width().toInt()
        val room=area.height()-(footer(content,background,width)?.let{it.height+GAP}?:0f)
        fun fits(text:String,size:Float)=layout(text,paint(content,background,size),width,background).height<=room
        val smallest=36f
        val stanzas=PoemCards.stanzas(content.body).let{all->stanza?.let(all::getOrNull)?.let(::listOf)?:all}
        val packed=PoemCards.pack(stanzas){fits(it,smallest)}
        val pages=packed.take(PoemCards.MOST)
        var size=if(shape==CardShape.STORY)66f else 58f
        while(size>smallest&&pages.any{!fits(it,size)})size-=2f
        return CardSet(content,background,shape,stanza,pages,maxOf(size,smallest),packed.size>PoemCards.MOST)
    }

    /** [width] is the width of the finished bitmap; the drawing itself is always laid out at full size. */
    fun draw(context:Context,set:CardSet,page:Int,width:Int=set.shape.width):Bitmap {
        val scale=width/set.shape.width.toFloat()
        val bitmap=Bitmap.createBitmap(width,Math.round(set.shape.height*scale),Bitmap.Config.ARGB_8888)
        try{
            val canvas=Canvas(bitmap)
            canvas.scale(scale,scale)
            background(context,canvas,set,width)
            words(canvas,set,page)
            return bitmap
        }catch(e:Throwable){bitmap.recycle();throw e}
    }

    private fun words(canvas:Canvas,set:CardSet,page:Int) {
        val area=area(set.background,set.shape);val width=area.width().toInt()
        val words=layout(set.pages[page],paint(set.content,set.background,set.textSize),width,set.background)
        val foot=footer(set.content,set.background,width)
        val total=words.height+(foot?.let{it.height+GAP}?:0f)
        canvas.save()
        canvas.translate(area.left,area.top+((area.height()-total)/2f).coerceAtLeast(0f))
        words.draw(canvas)
        if(foot!=null){canvas.translate(0f,words.height+GAP);foot.draw(canvas)}
        canvas.restore()
    }

    private fun background(context:Context,canvas:Canvas,set:CardSet,width:Int) {
        val w=set.shape.width.toFloat();val h=set.shape.height.toFloat();val story=set.shape==CardShape.STORY
        when(set.background){
            CardBackground.PAINTING->{
                val centre=if(story)Offset(w/2f,h*.21f) else Offset(w/2f,h*.17f)
                val radius=if(story)170f else 96f
                CanvasDrawScope().draw(Density(1f),LayoutDirection.Ltr,androidx.compose.ui.graphics.Canvas(canvas),Size(w,h)){
                    when(val art=set.content.art){
                        is CardArt.Poem->drawPoemSky(poemCover(art.id),centre,radius)
                        is CardArt.Wisdom->{
                            drawRect(Color(art.cloth))
                            drawRect(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.42f))))
                            drawEditorialMotif(art.motif,Color(LIGHT).copy(alpha=.72f),centre,radius)
                        }
                        CardArt.Writing->drawPoemSky(PoemCoverDesign(0xFF6A5D4C.toInt(),0xFF2A241D.toInt(),PoemMotif.QUILL),centre,radius)
                    }
                }
            }
            CardBackground.KITTENS->picture(context,R.drawable.a_parliament_of_kittens,width){art->
                // The kittens keep their proportions at the foot of the card. The plain wall is carried on above and
                // beside them in the picture's own colours, and the picture fades into it, so no edge shows.
                val s=(if(story)w*.8f else w*.62f)/art.width;val left=w-art.width*s;val top=if(story)1170f else 330f
                val visible=((h-top)/s).toInt().coerceAtMost(art.height)
                val across=IntArray(5){average(art,it*(art.width-1)/4,0)}
                val down=IntArray(5){average(art,0,it*(visible-1)/4)}
                fun fill(shader:Shader,area:RectF)=canvas.drawRect(area,Paint().apply{this.shader=shader})
                canvas.drawColor(across[0])
                fill(LinearGradient(left,0f,w,0f,across,null,Shader.TileMode.CLAMP),RectF(left,0f,w,h))
                fill(LinearGradient(0f,top,0f,h,down,null,Shader.TileMode.CLAMP),RectF(0f,top,left+FADE,h))
                val area=RectF(left,top,w,top+visible*s)
                canvas.saveLayer(area,null)
                canvas.drawBitmap(art,Rect(0,0,art.width,visible),area,Paint(Paint.FILTER_BITMAP_FLAG))
                fun fade(shader:Shader)=canvas.drawRect(area,Paint().apply{this.shader=shader;xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_IN)})
                fade(LinearGradient(0f,top,0f,top+FADE/2f,0,OPAQUE,Shader.TileMode.CLAMP))
                fade(LinearGradient(left,0f,left+FADE,0f,0,OPAQUE,Shader.TileMode.CLAMP))
                canvas.restore()
            }
            CardBackground.MIST->picture(context,R.drawable.rose_in_the_mist,width){art->
                val tall=(art.width*h/w).toInt().coerceAtMost(art.height)
                val from=if(story)0 else ((art.height-tall)*.3f).toInt()
                canvas.drawBitmap(art,Rect(0,from,art.width,from+tall),RectF(0f,0f,w,h),Paint(Paint.FILTER_BITMAP_FLAG))
                // Dusk over the pale sky, where the words are; the leaves below keep their own colour.
                canvas.drawRect(0f,0f,w,h,Paint().apply{shader=LinearGradient(0f,0f,0f,h,intArrayOf(0x99301A22.toInt(),0x99301A22.toInt(),0x5C1C1016),floatArrayOf(0f,.55f,1f),Shader.TileMode.CLAMP)})
            }
        }
    }
    /** The wall's colour around one point, without the grain of the photograph. */
    private fun average(art:Bitmap,x:Int,y:Int):Int {
        val side=16
        val left=(x-side/2).coerceIn(0,art.width-side);val top=(y-side/2).coerceIn(0,art.height-side)
        val pixels=IntArray(side*side);art.getPixels(pixels,0,side,left,top,side,side)
        fun mean(shift:Int)=pixels.sumOf{it ushr shift and 255}/pixels.size
        return OPAQUE or (mean(16) shl 16) or (mean(8) shl 8) or mean(0)
    }
    private inline fun picture(context:Context,id:Int,width:Int,use:(Bitmap)->Unit) {
        val art=BitmapFactory.decodeResource(context.resources,id,BitmapFactory.Options().apply{inScaled=false;inSampleSize=if(width<=560)2 else 1})
            ?:throw IOException("Picture unavailable")
        try{use(art)}finally{art.recycle()}
    }

    /** One full-size picture in memory at a time. Returns how many were saved. */
    suspend fun save(context:Context,set:CardSet):Int=withContext(Dispatchers.Default){
        set.pages.indices.forEach{page->
            ensureActive()
            val bitmap=draw(context,set,page)
            try{StudioGateway.save(context,bitmap,"aksara-card-${page+1}-")}finally{bitmap.recycle()}
        }
        set.pages.size
    }

    /** Copies live in the cache, one share at a time, and are readable only through the grant in this intent. */
    suspend fun share(context:Context,set:CardSet):Intent=withContext(Dispatchers.IO){
        val folder=File(context.cacheDir,"poem-cards")
        folder.deleteRecursively()
        if(!folder.mkdirs())throw IOException("Storage unavailable")
        val uris=set.pages.indices.map{page->
            ensureActive()
            val file=File(folder,"card-${page+1}.png")
            val bitmap=draw(context,set,page)
            try{file.outputStream().use{if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,it))throw IOException("Image could not be written.")}}finally{bitmap.recycle()}
            FileProvider.getUriForFile(context,context.packageName+".autonomous.files",file)
        }
        Intent.createChooser(shareIntent(uris),null)
    }
    internal fun shareIntent(uris:List<Uri>):Intent {
        val intent=if(uris.size==1)Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM,uris.first())
            else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM,ArrayList(uris))
        return intent.setType("image/png").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply{
            clipData=ClipData.newRawUri("",uris.first()).apply{uris.drop(1).forEach{addItem(ClipData.Item(it))}}
        }
    }
    private const val GAP=44f
    private const val FADE=96f
    private const val OPAQUE=0xFF000000.toInt()
}
