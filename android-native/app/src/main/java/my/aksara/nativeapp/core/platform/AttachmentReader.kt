package my.aksara.nativeapp.core.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Locale

data class Attachment(
    val name:String,
    val text:String="",
    val media:JSONObject?=null,
    val receipt:String?=null,
    val sizeBytes:Long=0,
    val previewBitmap:Bitmap?=null,
    val previewMime:String="",
    val durationMs:Long?=null
)
data class UploadCandidate(val name:String,val mimeType:String,val sizeBytes:Long)
object AttachmentReader {
    fun inspect(context:Context,uri:Uri):UploadCandidate {
        val resolver=context.contentResolver
        var name="lampiran"
        var size=-1L
        resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE),
            null,null,null)?.use { cursor ->
            if(cursor.moveToFirst()){
                val nameColumn=cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeColumn=cursor.getColumnIndex(OpenableColumns.SIZE)
                if(nameColumn>=0&&!cursor.isNull(nameColumn))name=cursor.getString(nameColumn)
                if(sizeColumn>=0&&!cursor.isNull(sizeColumn))size=cursor.getLong(sizeColumn)
            }
        }
        if(size<=0)size=runCatching{
            context.contentResolver.openAssetFileDescriptor(uri,"r")?.use{it.length}?:-1L
        }.getOrDefault(-1L)
        val extension=name.substringAfterLast(".","").lowercase(Locale.ROOT)
        val reported=resolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
        val mime=normalizedMime(extension,reported)
        return UploadCandidate(name,mime,size)
    }

    /** Bounded local PDF OCR. The temporary copy is deleted after the first three pages are read. */
    suspend fun readPdfLocally(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val temp = java.io.File.createTempFile("aksara-document-", ".pdf", context.cacheDir)
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("Dokumen PDF tidak boleh dibuka.")
            input.use { source ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 22 * 1024 * 1024) { "PDF melebihi had pemprosesan setempat 22 MiB." }
                        output.write(buffer, 0, count)
                    }
                    require(total > 0) { "PDF kosong." }
                }
            }
            NativeLocalOcr.read(context, temp)
        } finally {
            temp.delete()
        }
    }

    /** Images up to 22 MB use local compression. Larger supported assets use Files API. */
    fun needsLargeUpload(file:UploadCandidate):Boolean{
        // PDFs are processed locally through bounded OCR; never route them to cloud Files upload.
        if(file.mimeType=="application/pdf"||file.sizeBytes<=0)return false
        val image=file.mimeType in supportedImages
        val limit=when {
            image -> MAX_IMAGE_INPUT_BYTES.toLong()
            else -> MAX_INLINE_BYTES.toLong()
        }
        return (image||file.mimeType in inlineMedia)&&file.sizeBytes>limit
    }

    private val inlineMedia=setOf("image/jpeg","image/png","image/webp","image/gif",
        "audio/webm","audio/ogg","audio/mp4","audio/mpeg","audio/wav",
        "video/mp4","video/webm","application/pdf")
    private val supportedImages = setOf("image/jpeg","image/png","image/webp","image/heic","image/heif","image/gif")
    private const val MAX_INLINE_BYTES = 3_600_000
    private const val MAX_IMAGE_INPUT_BYTES = 22_000_000
    private const val MAX_LOCAL_PDF_BYTES = 22_000_000
    private fun extensionMime(extension:String):String?=when(extension) {
        "jpg","jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "heic" -> "image/heic"
        "heif" -> "image/heif"
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "weba" -> "audio/webm"
        "oga" -> "audio/ogg"
        "m4v" -> "video/mp4"
        "wav" -> "audio/wav"
        "ogg" -> "audio/ogg"
        "pdf" -> "application/pdf"
        else -> null
    }
    internal fun normalizedMime(extension:String,reported:String):String {
        val clean=reported.substringBefore(";").trim().lowercase(Locale.ROOT)
        val alias=when(clean) {
            "audio/x-wav","audio/wave","audio/vnd.wave"->"audio/wav"
            "application/ogg"->"audio/ogg"
            "audio/x-m4a","audio/m4a"->"audio/mp4"
            "audio/mp3","audio/x-mp3","audio/x-mpeg"->"audio/mpeg"
            "audio/x-ogg"->"audio/ogg"
            "video/x-m4v"->"video/mp4"
            "application/x-pdf"->"application/pdf"
            "image/jpg"->"image/jpeg"
            else->clean
        }
        val known=extensionMime(extension.lowercase(Locale.ROOT))
        return if(alias.isBlank()||alias=="application/octet-stream"||alias=="binary/octet-stream") known?:alias else alias
    }
    private val textExtensions=setOf("txt","md","markdown","csv","json","js","mjs",
        "ts","tsx","jsx","html","htm","css","py","sql","c","cc","cpp","h","hpp","kt","xml","yaml","yml",
        "log","out","conf","ini","toml","gradle","kts","sh","bash","rs","go","java","diff","patch","tsv","jsonl")
    suspend fun read(context:Context,uri:Uri):Attachment=withContext(Dispatchers.IO){
        val resolver=context.contentResolver
        val name=resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)
            ?.use { cursor -> if(cursor.moveToFirst())cursor.getString(0) else null }?:"lampiran"
        val reportedMime=resolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
        val extension=name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mime=normalizedMime(extension,reportedMime)
        val docx=extension=="docx"||mime=="application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        val image=mime in supportedImages
        val media=mime in inlineMedia || image
        val pdf=mime=="application/pdf"
        val limit=when {
            image -> MAX_IMAGE_INPUT_BYTES
            pdf -> MAX_LOCAL_PDF_BYTES
            media||docx -> MAX_INLINE_BYTES
            else -> 100_000
        }
        val bytes=resolver.openInputStream(uri)?.use{it.readBounded(limit+1)}
            ?:throw IllegalArgumentException("Fail tidak boleh dibaca.")
        require(bytes.size<=limit) {
            when {
                image -> "Gambar melebihi had 22 MB untuk pengecilan. Pilih gambar lebih kecil."
                pdf -> "PDF melebihi had OCR setempat 22 MB."
                media -> "Lampiran melebihi had penghantaran terus 3.6 MB. Pilih klip atau fail lebih kecil."
                docx -> "Dokumen DOCX melebihi had 3.6 MB."
                else -> "Dokumen teks melebihi had 100 KB."
            }
        }
        val result=when {
            docx -> Attachment(name,text=DocxTextExtractor.extract(bytes))
            pdf -> {
                require(bytes.size>=5 && bytes.copyOfRange(0,5).contentEquals("%PDF-".toByteArray())) {
                    "Kandungan PDF tidak sah."
                }
                val temp=java.io.File.createTempFile("aksara-document-",".pdf",context.cacheDir)
                try {
                    temp.writeBytes(bytes)
                    Attachment(name,text=NativeLocalOcr.read(context,temp))
                } finally { temp.delete() }
            }
            image -> {
                val (imageMime,processed)=prepareImage(bytes,mime)
                Attachment(name,media=JSONObject().put("name",name)
                    .put("mimeType",imageMime).put("data",Base64.encodeToString(processed,Base64.NO_WRAP)))
            }
            media -> Attachment(name,media=JSONObject().put("name",name)
                .put("mimeType",mime).put("data",Base64.encodeToString(bytes,Base64.NO_WRAP)))
            else -> {
                require(mime.startsWith("text/")||mime=="application/json"||
                    mime=="application/octet-stream"&&extension in textExtensions||
                    extension in textExtensions){"Format fail ini belum disokong untuk analisis."}
                require(!bytes.contains(0)){"Fail binari tidak boleh dibaca sebagai teks."}
                val decoder=Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                val content=try{decoder.decode(ByteBuffer.wrap(bytes)).toString()}
                    catch(_:Exception){throw IllegalArgumentException("Fail teks mesti menggunakan UTF-8 yang sah.")}
                Attachment(name,text=content)
            }
        }
        result.copy(sizeBytes=bytes.size.toLong())
    }

    /**
     * Camera photos frequently exceed the Netlify buffered payload cap.
     * Shrink *real image bytes* into the existing verified Gemini inlineData contract;
     * never silently truncate an image or send a fake attachment.
     */
    internal fun prepareImage(raw:ByteArray,mime:String):Pair<String,ByteArray> {
        if(raw.size<=MAX_INLINE_BYTES && mime in inlineMedia && mime.startsWith("image/")) {
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeByteArray(raw,0,raw.size,bounds)
            require(bounds.outWidth in 1..16_000 && bounds.outHeight in 1..16_000){"Gambar tidak sah atau dimensi tidak disokong."}
            val detected=bounds.outMimeType.orEmpty()
            require(detected==mime){"Jenis MIME gambar tidak sepadan dengan kandungan sebenar."}
            return mime to raw
        }
        require(mime!="image/gif") { "GIF animasi terlalu besar untuk dihantar terus (3.6 MB)." }
        require(mime in supportedImages) { "Format gambar tidak disokong." }
        val dimensions=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeByteArray(raw,0,raw.size,dimensions)
        require(dimensions.outWidth in 1..16_000 && dimensions.outHeight in 1..16_000) {
            "Dimensi gambar tidak disokong atau fail rosak."
        }
        var sample=1
        while(maxOf(dimensions.outWidth,dimensions.outHeight)/sample>2560)sample*=2
        val options=BitmapFactory.Options().apply { inSampleSize=sample; inPreferredConfig=Bitmap.Config.ARGB_8888 }
        val decoded=BitmapFactory.decodeByteArray(raw,0,raw.size,options)
            ?:throw IllegalArgumentException("Gambar tidak dapat dibaca atau format tidak disokong.")
        var image=decoded
        try {
            // JPEG/HEIC EXIF orientation must not be lost during recompression.
            val orientation=runCatching {
                ExifInterface(ByteArrayInputStream(raw))
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL)
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            val angle=when(orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if(angle!=0f) {
                val rotated=Bitmap.createBitmap(image,0,0,image.width,image.height,
                    Matrix().apply{postRotate(angle)},true)
                if(rotated!==image){image.recycle();image=rotated}
            }
            if(image.hasAlpha()) {
                val opaque=Bitmap.createBitmap(image.width,image.height,Bitmap.Config.ARGB_8888)
                val canvas=Canvas(opaque)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(image,0f,0f,null)
                image.recycle();image=opaque
            }
            for(round in 0..4) {
                for(quality in intArrayOf(85,75,65,55)) {
                    val out=ByteArrayOutputStream()
                    check(image.compress(Bitmap.CompressFormat.JPEG,quality,out)){"Gambar gagal dimampatkan."}
                    val processed=out.toByteArray()
                    if(processed.size<=MAX_INLINE_BYTES)return "image/jpeg" to processed
                }
                if(round!=4) {
                    val smaller=Bitmap.createScaledBitmap(image,
                        maxOf(1,(image.width*.75f).toInt()),
                        maxOf(1,(image.height*.75f).toInt()),true)
                    if(smaller!==image){image.recycle();image=smaller}
                }
            }
            throw IllegalArgumentException("Gambar terlalu besar selepas dimampatkan. Cuba gambar lebih kecil.")
        } finally { if(!image.isRecycled)image.recycle() }
    }
}

private fun java.io.InputStream.readBounded(limit:Int):ByteArray {
    val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
    while(out.size()<limit){
        val n=read(buffer,0,minOf(buffer.size,limit-out.size()))
        if(n<0)break
        if(n>0)out.write(buffer,0,n)
    }
    return out.toByteArray()
}
