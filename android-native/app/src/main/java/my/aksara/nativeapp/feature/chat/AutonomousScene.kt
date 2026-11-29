package my.aksara.nativeapp.feature.chat

import android.graphics.*
import org.json.JSONObject
import kotlin.math.*
import kotlin.random.Random

/** Bounded declarative scene, never executable model code. */
internal object AutonomousScene {
    enum class Style { PROMO, NEURON, SOLAR, WAVE, NETWORK, PARTICLES, TEXT, BARS, CUSTOM, PROJECTILE, PENDULUM, GEOMETRY3D }
    enum class Shape { CIRCLE, RECT, LINE, TEXT, ARROW }
    enum class Tone { GOLD, AQUA, BLUE, WHITE, RED, PURPLE }
    data class Element(val shape:Shape,val tone:Tone,val from:List<Double>,val to:List<Double>,
        val start:Double=0.0,val end:Double=1.0,val cycles:Int=1,val label:String="") {
        init {
            require(from.size==4&&to.size==4&&(from+to).all{it.isFinite()&&it in 0.0..1.0})
            require(start.isFinite()&&end.isFinite()&&start>=0&&end<=1&&end-start>=.05)
            require(cycles in 1..20&&label.length<=80&&label.none(Char::isISOControl))
            require(shape!=Shape.TEXT||label.isNotBlank())
        }
        fun at(progress:Double):List<Double>? {
            if(progress<start||progress>end)return null
            val p=((progress-start)/(end-start)).coerceIn(0.0,1.0)
            val local=if(cycles==1)p else (1-cos(p*cycles*2*PI))/2
            val eased=local*local*(3-2*local)
            return from.zip(to){a,b->a+(b-a)*eased}
        }
        fun encode()=JSONObject().put("shape",shape.name).put("tone",tone.name)
            .put("from",org.json.JSONArray(from)).put("to",org.json.JSONArray(to))
            .put("start",start).put("end",end).put("cycles",cycles).put("label",label)
    }
    data class Plan(val style:Style,val title:String="",val labels:List<String> = emptyList(),val values:List<Double> = emptyList(),val elements:List<Element> = emptyList()) {
        init {
            require(title.length<=100 && labels.size<=24 && labels.all{it.length in 1..64 && it.none(Char::isISOControl)})
            require(title.none(Char::isISOControl))
            require(values.size<=24 && values.all{it.isFinite() && it in 0.0..1.0e9})
            require(if(style==Style.BARS) labels.size in 2..24 && values.size==labels.size && values.any{it>0} else values.isEmpty())
            require(style!=Style.TEXT || labels.isNotEmpty())
            require(if(style==Style.CUSTOM) elements.size in 1..96 else elements.isEmpty())
        }
    }
    private fun barData(text:String):List<Pair<String,Double>> {
        val pattern=Regex("""([\p{L}][\p{L}\p{N}_ -]{0,31})\s*=\s*(\d+(?:\.\d+)?)(?![\d.])""")
        return pattern.findAll(text).take(25).mapNotNull{m->
            val label=m.groupValues[1].trim()
            val value=m.groupValues[2].toDoubleOrNull()?:return@mapNotNull null
            label to value
        }.toList()
    }
    fun matchesBarData(text:String,plan:Plan):Boolean {
        val supplied=barData(text)
        return supplied.size==plan.labels.size&&supplied.zip(plan.labels.zip(plan.values)).all{(a,b)->
            a.first.equals(b.first,true)&&a.second==b.second
        }
    }
    internal fun promotionRequested(text:String):Boolean {
        val q=text.lowercase()
        return Regex("""\b(?:promosi|promo|iklan|advertisement|promotional)\b""").containsMatchIn(q)&&
            Regex("""\baksara\s+a\.?i\.?\b""").containsMatchIn(q)&&
            !Regex("""\b(?:bukan|tanpa|jangan|not|no|without)\s+(?:video\s+)?(?:promosi|promo|iklan|advertisement|promotional)\b""").containsMatchIn(q)
    }
    fun known(text:String):Plan? {
        val q=text.lowercase()
        fun has(pattern:String)=Regex(pattern).containsMatchIn(q)
        if(has("""\b(carta bar|graf bar|bar chart)\b""")){
            // Only unambiguous user-supplied pairs after a colon, never invented numbers.
            val data=barData(text.substringAfter(':', ""))
            if(data.size in 2..24&&data.all{it.second in 0.0..1.0e9}&&data.any{it.second>0})return Plan(Style.BARS,"Carta bar",data.map{it.first},data.map{it.second})
            return null
        }
        val style=when {
            has("""\b(gerakan projektil|projectile motion|lintasan parabola)\b""")->Style.PROJECTILE
            has("""\b(pendulum|bandul)\b""")->Style.PENDULUM
            has("""\b(kubus 3d|3d cube|wireframe cube|kubus berputar)\b""")->Style.GEOMETRY3D
            has("""\b(neuron|neurons|sel saraf|neural network|rangkaian neural|neural animation)\b""")->Style.NEURON
            has("""\b(sistem solar|sistem suria|solar system|planet mengorbit)\b""")->Style.SOLAR
            has("""\b(gelombang sinus|sine wave|gelombang fizik|wave animation)\b""")->Style.WAVE
            has("""\b(particle animation|animasi partikel|animasi zarah)\b""")->Style.PARTICLES
            has("""\b(network animation|animasi rangkaian|network topology)\b""")->Style.NETWORK
            promotionRequested(text)->Style.PROMO
            has("""\b(?:abstrak|abstract)\b""")->Style.PARTICLES
            else->return null
        }
        return Plan(style,when(style){
            Style.NEURON->"Neural signals";Style.SOLAR->"Sistem suria";Style.WAVE->"Gelombang sinus"
            Style.PARTICLES->if(has("""\baksara\s+a\.?i\.?\b"""))"Aksara A.I. · Abstract motion" else "Particle motion";Style.NETWORK->"Network motion";Style.PROJECTILE->"Gerakan projektil";Style.PENDULUM->"Bandul";Style.GEOMETRY3D->"Kubus 3D";else->"Aksara A.I."
        })
    }
    fun decode(raw:String,allowPromo:Boolean=false):Plan {
        require(raw.length<=100000){"Pelan scene terlalu besar."}
        val json=JSONObject(raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
        require(json.keys().asSequence().all{it in setOf("style","title","labels","values","elements")})
        val styleName=json.getString("style")
        require(styleName!="UNSUPPORTED"){"Visual ini di luar renderer animasi tempatan. Gunakan /agent run media: jika tool media yang sesuai tersedia. Video generatif memerlukan model yang menyokongnya."}
        val style=Style.valueOf(styleName)
        require(style!=Style.PROMO||allowPromo){"Promosi Aksara mesti diminta secara jelas."}
        val labels=json.optJSONArray("labels")?.let{a->require(a.length()<=24);List(a.length()){a.getString(it)}}?:emptyList()
        val values=json.optJSONArray("values")?.let{a->require(a.length()<=24);List(a.length()){a.getDouble(it)}}?:emptyList()
        val elements=json.optJSONArray("elements")?.let{a->
            require(a.length()<=96)
            List(a.length()){i->
                val e=a.getJSONObject(i)
                require(e.keys().asSequence().all{it in setOf("shape","tone","from","to","start","end","cycles","label")})
                fun coords(key:String):List<Double>{val v=e.getJSONArray(key);require(v.length()==4);return List(4){v.getDouble(it)}}
                Element(Shape.valueOf(e.getString("shape")),Tone.valueOf(e.getString("tone")),
                    coords("from"),coords("to"),e.optDouble("start",0.0),e.optDouble("end",1.0),
                    e.optInt("cycles",1),e.optString("label",""))
            }
        }?:emptyList()
        return Plan(style,json.optString("title",""),labels,values,elements)
    }
    fun encode(plan:Plan):JSONObject=JSONObject().put("style",plan.style.name).put("title",plan.title)
        .put("labels",org.json.JSONArray(plan.labels)).put("values",org.json.JSONArray(plan.values))
        .put("elements",org.json.JSONArray(plan.elements.map{it.encode()}))
    fun restore(json:JSONObject):Plan {
        if(json.getString("style")=="PROMO")return Plan(Style.PROMO,"Aksara A.I.")
        return decode(json.toString())
    }

    /** One reused canvas/bitmap, deterministic frames. All coordinates are local and bounded. */
    class Renderer(private val plan:Plan,private val width:Int,private val height:Int,private val duration:Int,private val background:Bitmap?=null) {
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        private val bg=Color.rgb(8,13,24)
        private val gold=Color.rgb(238,190,97)
        private val aqua=Color.rgb(80,225,202)
        private val blue=Color.rgb(99,155,255)
        private val nodes=Random(73).let{r->List(25){Pair(100f+r.nextFloat()*800f,155f+r.nextFloat()*430f)}}
        private val links=nodes.indices.flatMap{i->(i+1 until nodes.size).filter{j->
            val dx=nodes[i].first-nodes[j].first;val dy=nodes[i].second-nodes[j].second
            dx*dx+dy*dy<37000f}.map{j->i to j}}
        private fun circle(c:Canvas,x:Float,y:Float,r:Float,color:Int){paint.color=color;paint.style=Paint.Style.FILL;c.drawCircle(x,y,r,paint)}
        private fun line(c:Canvas,x:Float,y:Float,a:Float,b:Float,color:Int,w:Float=2f){paint.color=color;paint.strokeWidth=w;paint.style=Paint.Style.STROKE;c.drawLine(x,y,a,b,paint);paint.style=Paint.Style.FILL}
        private fun text(c:Canvas,s:String,x:Float,y:Float,size:Float,color:Int=Color.WHITE,maxWidth:Float=850f){
            paint.color=color;paint.textSize=size;paint.typeface=Typeface.create("sans-serif",Typeface.BOLD)
            paint.textAlign=Paint.Align.CENTER;paint.style=Paint.Style.FILL
            if(paint.measureText(s)>maxWidth)paint.textSize=size*maxWidth/paint.measureText(s)
            c.drawText(s,x,y,paint)
        }
        private fun fade(color:Int,alpha:Int)=Color.argb(alpha.coerceIn(0,255),Color.red(color),Color.green(color),Color.blue(color))
        fun draw(canvas:Canvas,frame:Int,fps:Int){
            val t=frame.toFloat()/fps
            val progress=(t/duration).coerceIn(0f,1f)
            canvas.drawColor(bg)
            background?.let{image->
                val zoom=max(width.toFloat()/image.width,height.toFloat()/image.height)*(1f+0.05f*progress)
                val w=image.width*zoom;val h=image.height*zoom
                val left=(width-w)/2f;val top=(height-h)/2f
                canvas.drawBitmap(image,null,RectF(left,top,left+w,top+h),Paint(Paint.FILTER_BITMAP_FLAG))
                canvas.drawColor(Color.argb(105,8,13,24))
            }
            canvas.save()
            val scale=min(width/1000f,height/680f)
            canvas.translate((width-1000*scale)/2,(height-680*scale)/2);canvas.scale(scale,scale)
            text(canvas,plan.title.ifBlank{plan.style.name},500f,72f,40f,gold)
            when(plan.style){
                Style.NEURON,Style.NETWORK->{
                    links.forEachIndexed{k,(i,j)->
                        val (x,y)=nodes[i];val (a,b)=nodes[j]
                        line(canvas,x,y,a,b,fade(blue,65))
                        val p=(t*(.35f+(k%5)*.09f)+k*.137f)%1f
                        circle(canvas,x+(a-x)*p,y+(b-y)*p,9f,fade(aqua,45))
                        circle(canvas,x+(a-x)*p,y+(b-y)*p,3.5f,aqua)
                    }
                    nodes.forEachIndexed{i,(x,y)->
                        val beat=(sin(t*3+i*.8f)+1f)/2f
                        if(plan.style==Style.NEURON)for(k in 0..4){
                            val a=i*.7+k*2*PI/5
                            val ex=x+cos(a).toFloat()*22;val ey=y+sin(a).toFloat()*22
                            line(canvas,x,y,ex,ey,fade(aqua,95),1.5f)
                        }
                        circle(canvas,x,y,18f+beat*8f,fade(aqua,35));circle(canvas,x,y,7f+beat*3f,aqua)
                    }
                }
                Style.SOLAR->{
                    circle(canvas,500f,340f,50f,fade(gold,40));circle(canvas,500f,340f,31f,gold)
                    val names=listOf("Mercury","Venus","Earth","Mars","Jupiter","Saturn","Uranus","Neptune")
                    for(i in 0..7){
                        val rx=55f+i*50f;val ry=rx*.57f
                        paint.style=Paint.Style.STROKE;paint.color=fade(blue,70);paint.strokeWidth=1.5f
                        canvas.drawOval(500-rx,340-ry,500+rx,340+ry,paint)
                        val a=t*(1.7/(1+i*.38))+i*.8
                        val x=500+rx*cos(a).toFloat();val y=340+ry*sin(a).toFloat()
                        circle(canvas,x,y,if(i==4)13f else 6f+i*.45f,if(i==2)aqua else if(i%2==0)blue else gold)
                        text(canvas,names[i],x,y-13f,13f,Color.LTGRAY,95f)
                    }
                    text(canvas,"Ilustrasi orbit • bukan skala astronomi",500f,630f,20f,Color.LTGRAY)
                }
                Style.WAVE->{
                    for(i in 0..8){val y=140+i*52f;line(canvas,80f,y,920f,y,fade(blue,40),1f)}
                    line(canvas,80f,348f,920f,348f,fade(gold,120))
                    val path=Path()
                    for(i in 0..420){val x=80+i*2f;val y=348+125*sin(i*.035-t*3).toFloat();if(i==0)path.moveTo(x,y)else path.lineTo(x,y)}
                    paint.color=aqua;paint.style=Paint.Style.STROKE;paint.strokeWidth=5f;canvas.drawPath(path,paint);paint.style=Paint.Style.FILL
                    text(canvas,"y = A sin(kx − ωt)",500f,600f,26f,gold)
                }
                Style.PARTICLES->{
                    for(i in 0..75){val a=i*2.39996+t*(.25+i%4*.14);val radius=45f+i*4.5f
                        val x=500+radius*cos(a).toFloat();val y=340+radius*.65f*sin(a).toFloat()
                        circle(canvas,x,y,10f,fade(if(i%3==0)gold else aqua,36));circle(canvas,x,y,3.5f,if(i%3==0)gold else aqua)}
                }
                Style.TEXT,Style.PROMO->{
                    val lines=if(plan.style==Style.PROMO)listOf("AKSARA A.I.","Adaptive Intelligence","Kali Linux • Agentic AI","Antara Aksara dan Code")else plan.labels
                    val q=progress*lines.size;val i=q.toInt().coerceIn(lines.indices)
                    val a=(sin((q-i)*PI)*255).toInt().coerceIn(0,255)
                    text(canvas,lines[i],500f,340f,62f,fade(aqua,max(40,a)))
                }
                Style.PROJECTILE->{
                    val q=(t/4f)%1f
                    fun px(p:Float)=110f+780f*p
                    fun py(p:Float)=560f-4f*340f*p*(1-p)
                    line(canvas,100f,560f,920f,560f,fade(blue,120))
                    for(i in 1..60)line(canvas,px((i-1)/60f),py((i-1)/60f),px(i/60f),py(i/60f),fade(aqua,90))
                    circle(canvas,px(q),py(q),20f,fade(gold,55));circle(canvas,px(q),py(q),10f,gold)
                    text(canvas,"Model ilustrasi • tanpa rintangan udara",500f,625f,22f,Color.LTGRAY)
                }
                Style.PENDULUM->{
                    val theta=.45f*cos(t*2.4f)
                    val x=500f+375f*sin(theta);val y=155f+375f*cos(theta)
                    line(canvas,380f,155f,620f,155f,blue,5f)
                    line(canvas,500f,155f,x,y,aqua,4f)
                    circle(canvas,500f,155f,7f,gold);circle(canvas,x,y,25f,gold)
                    text(canvas,"Hampiran sudut kecil",500f,625f,22f,Color.LTGRAY)
                }
                Style.GEOMETRY3D->{
                    val points=(0..7).map{i->
                        val x=if(i and 1==0)-1.0 else 1.0
                        val y=if(i and 2==0)-1.0 else 1.0
                        val z=if(i and 4==0)-1.0 else 1.0
                        val a=t*.7;val b=.45+t*.22
                        val xx=x*cos(a)+z*sin(a);val zz=-x*sin(a)+z*cos(a)
                        val yy=y*cos(b)-zz*sin(b);val depth=y*sin(b)+zz*cos(b)
                        val k=550.0/(4.5+depth)
                        (500+xx*k).toFloat() to (350+yy*k).toFloat()
                    }
                    for(i in 0..7)for(bit in listOf(1,2,4)){
                        val j=i xor bit;if(j>i)line(canvas,points[i].first,points[i].second,points[j].first,points[j].second,aqua,4f)
                    }
                    for((x,y) in points)circle(canvas,x,y,5f,gold)
                    text(canvas,"Unjuran perspektif geometri 3D",500f,625f,22f,Color.LTGRAY)
                }
                Style.CUSTOM->{
                    canvas.save();canvas.clipRect(35f,110f,965f,625f)
                    for(element in plan.elements){
                        val v=element.at(progress.toDouble())?:continue
                        val x=50f+v[0].toFloat()*900f;val y=120f+v[1].toFloat()*490f
                        val color=when(element.tone){Tone.GOLD->gold;Tone.AQUA->aqua;Tone.BLUE->blue;Tone.WHITE->Color.WHITE;Tone.RED->Color.rgb(246,100,120);Tone.PURPLE->Color.rgb(178,125,255)}
                        val w=v[2].toFloat();val h=v[3].toFloat()
                        when(element.shape){
                            Shape.CIRCLE->{val radius=(w*100).coerceIn(3f,100f);circle(canvas,x,y,radius+5,fade(color,35));circle(canvas,x,y,radius,color)}
                            Shape.RECT->{paint.color=color;paint.style=Paint.Style.FILL;canvas.drawRoundRect(x-w*450,y-h*245,x+w*450,y+h*245,8f,8f,paint)}
                            Shape.LINE,Shape.ARROW->{
                                val ex=50+w*900;val ey=120+h*490
                                line(canvas,x,y,ex,ey,color,4f)
                                if(element.shape==Shape.ARROW){val a=atan2(ey-y,ex-x);for(sign in listOf(-1,1))line(canvas,ex,ey,ex-15*cos(a+sign*.5f),ey-15*sin(a+sign*.5f),color,4f)}
                            }
                            Shape.TEXT->text(canvas,element.label,x,y,(w*60).coerceIn(14f,60f),color,850f)
                        }
                        if(element.shape!=Shape.TEXT&&element.label.isNotBlank())text(canvas,element.label,x,y-12f,19f,Color.WHITE,250f)
                    }
                    canvas.restore()
                }
                Style.BARS->{
                    val largest=plan.values.maxOrNull()?:1.0
                    val spacing=800f/plan.labels.size
                    for(i in plan.labels.indices){
                        val x=100f+spacing*(i+.5f);val h=(plan.values[i]/largest*370*min(1f,progress*3)).toFloat()
                        paint.color=if(i%2==0)aqua else blue;paint.style=Paint.Style.FILL
                        canvas.drawRoundRect(x-spacing*.32f,540-h,x+spacing*.32f,540f,7f,7f,paint)
                        text(canvas,plan.values[i].toString(),x,525-h,20f,Color.WHITE,spacing*.9f)
                        text(canvas,plan.labels[i],x,575f,19f,Color.LTGRAY,spacing*.95f)
                    }
                    text(canvas,"Data yang diberi pengguna",500f,630f,18f,Color.LTGRAY)
                }
            }
            canvas.restore()
        }
    }
}
