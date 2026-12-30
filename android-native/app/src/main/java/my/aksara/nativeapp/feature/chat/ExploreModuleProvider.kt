package my.aksara.nativeapp.feature.chat

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import app.concat.editor.ConcatApplication
import acr.browser.lightning.aksara.BrowserExploreReader
import dev.warden.WardenExploreReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** Same-UID typed read only, in the existing owner process of each integrated module. No database path, file,
 * query SQL, method name, mutation, network operation or content URIs can be supplied by a model. */
internal abstract class ExploreModuleProvider:ContentProvider(){
    protected abstract suspend fun read(selector:String):ExploreContent.Result
    override fun onCreate()=true
    override fun call(method:String,arg:String?,extras:Bundle?):Bundle?{
        check(Binder.getCallingUid()==Process.myUid()){"Explore read is local to Aksara"}
        val selector=arg.orEmpty()
        if(method!="read"||extras?.isEmpty==false||selector.length>200||selector.any{it.isISOControl()})return null
        val result=try {
            runBlocking(Dispatchers.IO){withTimeoutOrNull(5_000){read(selector)}}
        }catch(_:Exception){null}
        return Bundle().apply{
            putBoolean("found",result?.found==true)
            putString("text",result?.text?.take(7_500)?: "Module source unavailable. No content was guessed.")
        }
    }
    override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor?=null
    override fun getType(uri:Uri):String?=null
    override fun insert(uri:Uri,values:ContentValues?):Uri?=null
    override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?)=0
    override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?)=0
}

internal class EditorExploreProvider:ExploreModuleProvider(){
    override suspend fun read(selector:String):ExploreContent.Result {
        val owner=context?:return ExploreContent.Result("Editor unavailable.",false)
        val rows=ConcatApplication.of(owner).api.listProjects()
        return ExploreContent.select("Editor · native project list",rows.map{row->
            ExploreContent.Entry(row.name.take(200),"Editor · project metadata"){
                "Resolution: ${row.width} × ${row.height}\nFrame rate: ${row.rateNum}/${row.rateDen}\nOpened at: ${row.openedAt}\nProject metadata only; timeline and media were not opened."
            }
        },selector)
    }
}

internal class BrowserExploreProvider:ExploreModuleProvider(){
    override suspend fun read(selector:String):ExploreContent.Result{
        val rows=BrowserExploreReader.read(selector)
        return ExploreContent.select("Browser · ordinary history/bookmarks",rows.distinctBy{it.kind to it.title}.map{row->
            ExploreContent.Entry(row.title,"Browser · "+row.kind){
                "Title: ${row.title}\nKind: ${row.kind}"+(row.at?.let{"\nVisited: "+java.time.Instant.ofEpochMilli(it)}?:"")+
                    "\nPage metadata only; content/URL/incognito not read."
            }
        },selector)
    }
}

internal class WardenExploreProvider:ExploreModuleProvider(){
    override suspend fun read(selector:String):ExploreContent.Result{
        return ExploreContent.Result("Source: Warden · active protection/aggregate rules\n"+WardenExploreReader.read(),true)
    }
}
