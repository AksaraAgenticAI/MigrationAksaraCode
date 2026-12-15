package my.aksara.nativeapp.core.design

/** Presentation only: adapt explicit chat math delimiters to Markwon's documented
 * double-dollar inline and line-delimited block syntax. Keep persisted/copy source intact. */
internal fun chatMathCandidate(value:String):Boolean =
    value.contains('$')||value.contains("\\(")||value.contains("\\[")

internal fun normalizeChatMath(source:String):String {
    if(!chatMathCandidate(source))return source
    val dollar='$'
    val double="$dollar$dollar"
    val out=StringBuilder(source.length)
    var i=0
    fun escaped(at:Int):Boolean {
        var previous=at-1
        var slashes=0
        while(previous>=0&&source[previous]=='\\'){slashes++;previous--}
        return slashes%2==1
    }
    fun closing(token:String,start:Int):Int {
        var at=source.indexOf(token,start)
        while(at>=0&&escaped(at))at=source.indexOf(token,at+token.length)
        return at
    }
    fun block(value:String){
        if(out.isNotEmpty()&&out.last()!='\n')out.append('\n')
        out.append(double).append('\n').append(value.trim()).append('\n').append(double).append('\n')
    }
    while(i<source.length){
        // Never interpret code spans or fenced code as math.
        if(source[i]=='\u0060'||(source[i]=='~'&&source.startsWith("~~~",i)&&(i==0||source[i-1]=='\n'))){
            val symbol=source[i]
            var end=i+1
            while(end<source.length&&source[end]==symbol)end++
            val count=end-i
            if(symbol=='\u0060'||count>=3){
                val token=source.substring(i,end)
                val close=source.indexOf(token,end)
                if(close<0){out.append(source.substring(i));break}
                out.append(source.substring(i,close+count));i=close+count;continue
            }
        }
        if(!escaped(i)&&source.startsWith("\\[",i)){
            val close=closing("\\]",i+2)
            if(close>=0){val value=source.substring(i+2,close);if(value.isNotBlank()){block(value);i=close+2;continue}}
        }
        if(!escaped(i)&&source.startsWith("\\(",i)){
            val close=closing("\\)",i+2)
            if(close>=0){
                val value=source.substring(i+2,close)
                if(value.isNotBlank()&&!value.contains('\n')){out.append(double).append(value).append(double);i=close+2;continue}
            }
        }
        if(!escaped(i)&&source.startsWith(double,i)){
            val close=closing(double,i+2)
            if(close>=0){
                val value=source.substring(i+2,close)
                val lineStart=source.lastIndexOf('\n',i-1)+1
                val lineEnd=source.indexOf('\n',close+2).let{if(it<0)source.length else it}
                if(value.isNotBlank()&&!value.contains('\n')&&source.substring(lineStart,i).isBlank()&&source.substring(close+2,lineEnd).isBlank()){
                    block(value);i=lineEnd;continue
                }
                out.append(source.substring(i,close+2));i=close+2;continue
            }
        }
        if(source[i]==dollar&&!escaped(i)&&!source.startsWith(double,i)){
            val close=closing(dollar.toString(),i+1)
            if(close>i+1&&(close+1>=source.length||(source[close+1]!=dollar&&!source[close+1].isDigit()))){
                val expr=source.substring(i+1,close)
                // Ordinary prices and currency-separated prose remain ordinary text.
                val mathLike=expr.any{it in "\\^_={}+-*/<>"}||expr.all{it.isLetter()}&&expr.length<=8
                if(expr.length<=2048&&expr==expr.trim()&&!expr.contains('\n')&&mathLike){
                    out.append(double).append(expr).append(double);i=close+1;continue
                }
            }
        }
        out.append(source[i]);i++
    }
    return out.toString()
}
