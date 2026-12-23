package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import my.aksara.nativeapp.core.linux.LinuxVaultPaths

/** Recursive transfer and ZIP operations use fresh staging, no overwrite, no links. */
internal object WorkspaceArchives {
    private const val MAX_ENTRIES=5000
    private const val MAX_DEPTH=24
    private const val MAX_TOTAL=512L*1024*1024
    private class Budget {
        var entries=0
        var bytes=0L
        fun entry(depth:Int){require(depth<=MAX_DEPTH&&++entries<=MAX_ENTRIES){"Depth or item count limit reached."}}
        fun copy(input:InputStream,output:OutputStream){
            val buffer=ByteArray(65536)
            var fileBytes=0L
            while(true){
                if(Thread.currentThread().isInterrupted)throw InterruptedException()
                val n=input.read(buffer);if(n<0)break
                bytes+=n;fileBytes+=n
                require(bytes<=MAX_TOTAL&&fileBytes<=WorkspaceOperations.MAX_BYTES){"Had saiz arkib/pemindahan."}
                output.write(buffer,0,n)
            }
        }
    }
    private fun safeSegment(name:String):Boolean =
        name.isNotBlank()&&name!="."&&name!=".."&&name.length<=255&&
            name.none{it=='/'||it=='\\'||it.code<32}
    internal fun segments(name:String):List<String>{
        val value=name.removeSuffix("/")
        val parts=value.split('/')
        require(parts.size<=MAX_DEPTH&&parts.all(::safeSegment)){"Archive path is unsafe."}
        return parts
    }
    private fun stage(context:Context)=Files.createTempDirectory(context.filesDir.toPath(),"aksara-explorer-").toFile()
    private fun destination(root:File,parts:List<String>,name:String)=WorkspaceOperations.child(root,parts,name)
    fun unzip(context:Context,root:File,parts:List<String>,name:String):String{
        val source=WorkspaceOperations.regular(root,parts,name)
        val target=destination(root,parts,name.substringBeforeLast('.',name)+"-extracted")
        require(!target.exists())
        val temp=stage(context)
        val budget=Budget()
        try{
            Files.newInputStream(source.toPath(),NOFOLLOW_LINKS).use{raw->
                ZipInputStream(raw.buffered()).use{zip->
                    val seen=HashSet<String>()
                    while(true){
                        val entry=zip.nextEntry?:break
                        val path=segments(entry.name)
                        budget.entry(path.size)
                        require(seen.add(path.joinToString("/"))){"Nama arkib berganda."}
                        val file=path.fold(temp){parent,part->File(parent,part)}
                        require(file.canonicalFile.toPath().startsWith(temp.canonicalFile.toPath()))
                        if(entry.isDirectory){require(file.isDirectory||file.mkdirs())}
                        else{
                            require(file.parentFile?.isDirectory==true||file.parentFile?.mkdirs()==true)
                            Files.newOutputStream(file.toPath(),CREATE_NEW,WRITE).use{budget.copy(zip,it)}
                        }
                        zip.closeEntry()
                    }
                }
            }
            require(budget.entries>0){"Arkib kosong."}
            Files.move(temp.toPath(),target.toPath())
            return "Diekstrak: "+target.name+" · "+budget.entries+" item"
        }finally{temp.deleteRecursively()}
    }
    fun zipCurrent(context:Context,root:File,parts:List<String>,name:String):String{
        val source=WorkspaceExplorerPolicy.resolve(root,parts)
        val target=destination(root,parts,name)
        require(name.endsWith(".zip",true)&&!target.exists())
        val temp=Files.createTempFile(context.cacheDir.toPath(),"aksara-archive-",".zip")
        val budget=Budget()
        try{
            ZipOutputStream(Files.newOutputStream(temp)).use{zip->
                fun walk(directory:File,prefix:String,depth:Int){
                    require(!Files.isSymbolicLink(directory.toPath())&&directory.canonicalFile.toPath().startsWith(source.canonicalFile.toPath()))
                    Files.newDirectoryStream(directory.toPath()).use{children->
                        for(path in children){
                            val file=path.toFile()
                            if(Files.isSymbolicLink(path)||!safeSegment(file.name))continue
                            val relative=prefix+file.name
                            if(!LinuxVaultPaths.includeInBackup(relative))continue
                            budget.entry(depth)
                            if(Files.isDirectory(path,NOFOLLOW_LINKS)){
                                zip.putNextEntry(ZipEntry(relative+"/"));zip.closeEntry()
                                walk(file,relative+"/",depth+1)
                            }else if(Files.isRegularFile(path,NOFOLLOW_LINKS)){
                                zip.putNextEntry(ZipEntry(relative))
                                Files.newInputStream(path,NOFOLLOW_LINKS).use{budget.copy(it,zip)}
                                zip.closeEntry()
                            }
                        }
                    }
                }
                walk(source,"",1)
            }
            require(budget.entries>0){"No eligible file."}
            Files.move(temp,target.toPath())
            return "ZIP: "+target.name+" · "+budget.entries+" items (common credentials and symlinks are excluded)"
        }finally{Files.deleteIfExists(temp)}
    }
    fun importTree(context:Context,root:File,parts:List<String>,tree:Uri):String{
        require(tree.scheme=="content")
        val resolver=context.contentResolver
        val docId=DocumentsContract.getTreeDocumentId(tree)
        val temp=stage(context)
        val target=destination(root,parts,"android-tree-"+UUID.randomUUID().toString().take(8))
        val budget=Budget()
        val visited=HashSet<String>()
        try{
            fun walk(parentId:String,folder:File,depth:Int){
                require(visited.add(parentId)){"Kitaran direktori dikesan."}
                val children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,parentId)
                val projection=arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE)
                resolver.query(children,projection,null,null,null)?.use{cursor->
                    while(cursor.moveToNext()){
                        val id=cursor.getString(0);val name=cursor.getString(1);val mime=cursor.getString(2)
                        require(safeSegment(name))
                        budget.entry(depth)
                        val file=File(folder,name);require(!file.exists())
                        if(mime==DocumentsContract.Document.MIME_TYPE_DIR){
                            require(file.mkdir());walk(id,file,depth+1)
                        }else{
                            val uri=DocumentsContract.buildDocumentUriUsingTree(tree,id)
                            resolver.openInputStream(uri)?.use{input->Files.newOutputStream(file.toPath(),CREATE_NEW,WRITE).use{budget.copy(input,it)}}
                                ?:error("Document could not be read.")
                        }
                    }
                }?:error("Android folder could not be read.")
            }
            walk(docId,temp,1)
            require(budget.entries>0){"Folder kosong."}
            Files.move(temp.toPath(),target.toPath())
            return "Folder Android diimport: "+target.name+" · "+budget.entries+" item"
        }finally{temp.deleteRecursively()}
    }
    fun exportTree(context:Context,root:File,parts:List<String>,tree:Uri):String{
        require(tree.scheme=="content")
        val source=WorkspaceExplorerPolicy.resolve(root,parts)
        val resolver=context.contentResolver
        val parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
        val label="aksara-export-"+UUID.randomUUID().toString().take(8)
        val dest=DocumentsContract.createDocument(resolver,parent,DocumentsContract.Document.MIME_TYPE_DIR,label)
            ?:error("Destination folder could not be created.")
        val budget=Budget()
        var success=false
        try{
            fun walk(folder:File,to:Uri,prefix:String,depth:Int){
                require(!Files.isSymbolicLink(folder.toPath())&&folder.canonicalFile.toPath().startsWith(source.canonicalFile.toPath()))
                Files.newDirectoryStream(folder.toPath()).use{children->
                    for(path in children){
                        val file=path.toFile()
                        if(Files.isSymbolicLink(path)||!safeSegment(file.name))continue
                        val relative=prefix+file.name
                        if(!LinuxVaultPaths.includeInBackup(relative))continue
                        budget.entry(depth)
                        if(Files.isDirectory(path,NOFOLLOW_LINKS)){
                            val child=DocumentsContract.createDocument(resolver,to,DocumentsContract.Document.MIME_TYPE_DIR,file.name)
                                ?:error("Subfolder could not be created.")
                            walk(file,child,relative+"/",depth+1)
                        }else if(Files.isRegularFile(path,NOFOLLOW_LINKS)){
                            val child=DocumentsContract.createDocument(resolver,to,"application/octet-stream",file.name)
                                ?:error("Document could not be created.")
                            resolver.openOutputStream(child,"w")?.use{out->Files.newInputStream(path,NOFOLLOW_LINKS).use{budget.copy(it,out)}}
                                ?:error("Document could not be written.")
                        }
                    }
                }
            }
            walk(source,dest,"",1)
            success=true
            return "Folder dieksport: "+label+" · "+budget.entries+" item"
        }finally{if(!success)runCatching{DocumentsContract.deleteDocument(resolver,dest)}}
    }
}
