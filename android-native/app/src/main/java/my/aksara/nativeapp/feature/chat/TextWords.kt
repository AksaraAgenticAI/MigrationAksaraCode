package my.aksara.nativeapp.feature.chat

/** The words of a text: every longest run of letters and digits. Archives are read word by word, so no pattern is used. */
internal object TextWords {
    /** As \p{L} and \p{N}. */
    fun isWord(point:Int):Boolean =
        if(point<128)point in 'a'.code..'z'.code||point in 'A'.code..'Z'.code||point in '0'.code..'9'.code
        else Character.isLetter(point)||when(Character.getType(point).toByte()){
            Character.DECIMAL_DIGIT_NUMBER,Character.LETTER_NUMBER,Character.OTHER_NUMBER->true
            else->false
        }

    /** Each word in order, with its number of letters and digits. */
    inline fun each(text:String,word:(String,Int)->Unit) {
        var start=-1
        var letters=0
        var index=0
        while(index<text.length){
            val point=text.codePointAt(index)
            if(isWord(point)){
                if(start<0){start=index;letters=0}
                letters++
            }else if(start>=0){
                word(text.substring(start,index),letters)
                start=-1
            }
            index+=Character.charCount(point)
        }
        if(start>=0)word(text.substring(start),letters)
    }
}
