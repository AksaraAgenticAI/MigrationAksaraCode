package my.aksara.nativeapp

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.embedding.E5SmallAssetInstaller
import my.aksara.nativeapp.core.embedding.E5SmallEmbeddingRuntimeFactory
import my.aksara.nativeapp.core.embedding.EmbeddingPurpose
import org.junit.Assert.*
import org.junit.Test

/** Libraries that find classes, methods or fields by name, which R8 cannot follow. The same checks run against
 * the minified application with -PaksaraTestBuildType=benchmark. */
class ReflectiveLibrariesTest {
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun latexBuildsPredefinedFormulasFromXml(){
        val drawable=ru.noties.jlatexmath.JLatexMathDrawable.builder("\\frac{a}{b}+\\sqrt{x}\\neq\\hbar\\cong\\textcolor{red}{y}").textSize(40f).build()
        assertTrue(drawable.intrinsicWidth>40&&drawable.intrinsicHeight>40)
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
