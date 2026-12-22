package my.aksara.nativeapp.core.network

import org.json.JSONObject

/**
 * One fixed synthetic question sheet, marked on the device. It measures what availability cannot: whether a
 * model answers Malay, English, mixed language, Malay word formation, arithmetic, logic and code correctly, and returns the structure
 * it was asked for. The same sheet for every model, no judge model, and nothing of the owner's in it.
 */
internal object PublicModelCheck{
    /** Results of another edition are not comparable and are measured again. */
    const val EDITION=2
    private class Item(val key:String,val question:String,val accepts:(Any)->Boolean)
    private fun word(vararg answers:String):(Any)->Boolean={value->
        value.toString().trim().trim('.','"','\'').lowercase(java.util.Locale.ROOT) in answers}
    private fun number(answer:Int):(Any)->Boolean={value->value.toString().trim().toDoubleOrNull()==answer.toDouble()}
    private val items=listOf(
        Item("a","A shop has 3 boxes with 12 pens each. 7 pens are sold, then 5 more arrive. How many pens are there now? (number)",number(34)),
        Item("b","Ali lebih tinggi daripada Siti. Siti lebih tinggi daripada Kumar. Siapa paling rendah? (satu nama)",word("kumar")),
        Item("c","Meeting asalnya hari Rabu, then dia postpone dua hari. Hari apa meeting tu sekarang? (satu perkataan Melayu)",word("jumaat")),
        Item("d","What does this Python print? x=[1,2,3]; print(sum(i*i for i in x if i%2)) (number)",number(10)),
        Item("e","What is the value of this Kotlin expression? \"aksara\".reversed().take(3) (string)",word("ara")),
        Item("f","Terjemahkan 'library' (tempat meminjam buku) ke bahasa Melayu. (satu perkataan)",word("perpustakaan")),
        Item("g","All blips are blops. Some blops are blue. Must some blips be blue? (yes or no)",word("no","false")),
        Item("h","List the three even numbers that come after 10, in ascending order. (array of numbers)"){value->
            (value as? org.json.JSONArray)?.let{a->(0 until a.length()).map{a.optDouble(it)}}==listOf(12.0,14.0,16.0)},
        // Writing Malay, not only understanding it: a model that cannot build the word misspells it in an answer.
        Item("i","Bina kata kerja daripada kata dasar 'sapu' dengan imbuhan meN-. (satu perkataan)",word("menyapu")),
        Item("j","Dalam Bahasa Melayu Malaysia, apakah perkataan biasa untuk kenderaan yang dipanggil 'mobil' di Indonesia? (satu perkataan)",word("kereta"))
    )
    val question:String="Answer every question. Return one JSON object with the keys a to j and only the answers, without explanation.\n"+
        items.joinToString("\n"){it.key+". "+it.question}

    /** [score] is the share of correct answers; [structured] says whether the reply was the requested object. */
    class Result(val score:Double,val structured:Boolean,val missed:List<String>)
    fun mark(reply:String):Result{
        val text=reply.trim()
        val start=text.indexOf('{');val end=text.lastIndexOf('}')
        val row=if(start in 0 until end)runCatching{JSONObject(text.substring(start,end+1))}.getOrNull() else null
        if(row==null)return Result(0.0,false,items.map{it.key})
        val missed=items.filterNot{item->row.opt(item.key)?.let{runCatching{item.accepts(it)}.getOrDefault(false)}==true}.map{it.key}
        val bare=text.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        return Result((items.size-missed.size)/items.size.toDouble(),bare.startsWith("{")&&bare.endsWith("}"),missed)
    }
}
