package my.aksara.nativeapp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import my.aksara.engine.runtime.JavaScriptEngine
import my.aksara.engine.runtime.RuntimeClient
import my.aksara.nativeapp.core.embedding.E5SmallAssetInstaller
import my.aksara.nativeapp.core.embedding.E5SmallEmbeddingRuntimeFactory
import my.aksara.nativeapp.core.embedding.EmbeddingPurpose
import my.aksara.nativeapp.feature.chat.CameraExposureFusion
import my.aksara.nativeapp.feature.chat.CameraObjectVision
import org.junit.Assert.*
import org.junit.Test

/** Libraries that find classes, methods or fields by name, which R8 cannot follow. The same checks run against
 * the minified application with -PaksaraTestBuildType=benchmark. */
class ReflectiveLibrariesTest {
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    private fun picture(tint:Int)=Bitmap.createBitmap(320,240,Bitmap.Config.ARGB_8888).also{b->
        Canvas(b).apply{drawColor(tint);drawCircle(160f,120f,70f,Paint().apply{color=Color.WHITE})}}

    @Test fun rhinoFindsItsLazyBuiltins(){
        assertEquals("44 42 [[1,2]] 2 8",JavaScriptEngine.execute(
            "const bytes=new Uint8Array([1,2,300]);const view=new DataView(new ArrayBuffer(8));"+
            "console.log(bytes[2],/(\\d+)/.exec('a42')[1],JSON.stringify(Array.from(new Map([[1,2]]))),new Float64Array(2).length,view.byteLength)"))
        assertTrue(runCatching{JavaScriptEngine.execute("null.x")}.exceptionOrNull()!!.message!!.contains("null"))
    }
    @Test fun sqliteReportsABadStatement()=runBlocking{
        val reply=runCatching{RuntimeClient(context).execute("sql","SELECT FROM WHERE")}.fold({it},{it.message.orEmpty()})
        assertTrue(reply,reply.contains("syntax",true))
    }
    @Test fun latexBuildsPredefinedFormulasFromXml(){
        val drawable=ru.noties.jlatexmath.JLatexMathDrawable.builder("\\frac{a}{b}+\\sqrt{x}\\neq\\hbar\\cong\\textcolor{red}{y}").textSize(40f).build()
        assertTrue(drawable.intrinsicWidth>40&&drawable.intrinsicHeight>40)
    }
    @Test fun openCvFusesAndThrowsItsOwnException()=runBlocking{
        val frames=listOf(0xff202020.toInt(),0xff606060.toInt(),0xffa0a0a0.toInt()).mapIndexed{i,tint->
            File(context.cacheDir,"fusion-$i.jpg").also{f->f.outputStream().use{picture(tint).compress(Bitmap.CompressFormat.JPEG,95,it)}}}
        val output=File(context.cacheDir,"fused.jpg")
        assertEquals(3,CameraExposureFusion.merge(context,frames,output).accepted)
        assertTrue(output.length()>0)
        assertThrows(org.opencv.core.CvException::class.java){
            org.opencv.imgproc.Imgproc.cvtColor(org.opencv.core.Mat(),org.opencv.core.Mat(),org.opencv.imgproc.Imgproc.COLOR_RGBA2RGB)}
        Unit
    }
    @Test fun mediaPipeRunsTheBundledDetector(){
        CameraObjectVision.open(context).use{detector->
            assertNotNull(detector.detect(com.google.mediapipe.framework.image.BitmapImageBuilder(picture(Color.GRAY)).build()).detections())}
    }
    @Test fun bundledE5RanksMeaningOffline()=runBlocking{
        E5SmallAssetInstaller(context).installIfNeeded()
        E5SmallEmbeddingRuntimeFactory.createIfInstalled(context)!!.use{e5->
            fun vector(text:String,purpose:EmbeddingPurpose)=e5.embed(text,purpose)
            val query=vector("Apa nama kucing saya?",EmbeddingPurpose.QUERY)
            fun score(text:String)=vector(text,EmbeddingPurpose.PASSAGE).let{p->query.indices.sumOf{(query[it]*p[it]).toDouble()}}
            assertEquals(384,query.size)
            assertTrue(score("Kucing pengguna bernama Comel.")>score("Mesyuarat bajet ditetapkan pada hari Isnin."))
        }
    }
}
