package my.aksara.nativeapp.core.linux

/**
 * The structure Bash would see in several pasted or typed lines: which words stand where a command is started, and
 * whether every quote, heredoc and compound command is closed. It reads shell grammar only (quoting, operators,
 * reserved words, heredocs, function definitions); nothing is executed and no wording is interpreted.
 */
internal class CortexShellText private constructor(private val text:String) {
    /** One started command: the word in command position and the arguments Bash would hand it. */
    class Command(val name:String){
        val arguments=mutableListOf<String>()
        var redirected=false
        /**
         * Arguments that read as running text: four or more with three plain words in a row, or a last word that closes
         * a sentence, and no option or redirection anywhere. A command line can look like this too (a list of package
         * names), so this is only ever a reason to ask, never to decide.
         */
        val sentence:Boolean get(){
            if(redirected||arguments.any{it.startsWith("-")})return false
            var run=0;var longest=0
            for(argument in arguments){run=if(plain.matches(argument))run+1 else 0;longest=maxOf(longest,run)}
            return arguments.size>=4&&longest>=3||arguments.size>=2&&closing.matches(arguments.last())
        }
        private companion object{val plain=Regex("[\\p{L}\\p{M}]+[,:.!?]?");val closing=Regex("[\\p{L}\\p{M}]{2,}[.!?]")}
    }
    val started=mutableListOf<Command>()
    val commands:List<String> get()=started.map{it.name}
    val functions=mutableSetOf<String>()
    var complete=true;private set
    private var i=0
    private val closers=ArrayDeque<String>()
    private val heredocs=ArrayDeque<Pair<String,Boolean>>()

    private fun meta(c:Char)=c.isWhitespace()||c in ";|&<>()"
    private fun skipQuoted(quote:Char){
        i++
        while(i<text.length&&text[i]!=quote){if(quote!='\''&&text[i]=='\\')i++;i++}
        if(i>=text.length)complete=false else i++
    }
    /** From an opening bracket to its match, across quotes and nested groups. */
    private fun skipGroup(open:Char,close:Char){
        var depth=0
        while(i<text.length){
            when(val c=text[i]){
                '\\'->i++
                '\'','"','`'->{skipQuoted(c);continue}
                open->depth++
                close->{depth--;if(depth==0){i++;return}}
            }
            i++
        }
        complete=false
    }
    private fun word():String{
        val start=i
        while(i<text.length&&!meta(text[i]))when(val c=text[i]){
            '\\'->{if(i==text.lastIndex)complete=false;i+=2}
            '\'','"','`'->skipQuoted(c)
            '$'->when(text.getOrNull(i+1)){'('->{i++;skipGroup('(',')')};'{'->{i++;skipGroup('{','}')};'\''->{i++;skipQuoted('\'')};else->i++}
            else->i++
        }
        i=i.coerceAtMost(text.length)
        return text.substring(start,i)
    }
    private fun blanks(){while(i<text.length)if(text[i]==' '||text[i]=='\t')i++ else if(text.startsWith("\\\n",i))i+=2 else return}
    private fun lineEnd(){while(i<text.length&&text[i]!='\n')i++}
    private fun close(word:String){if(closers.lastOrNull()==word)closers.removeLast() else complete=false}
    private fun heredocBodies(){
        while(heredocs.isNotEmpty()){
            val (end,tabs)=heredocs.removeFirst()
            var found=false
            while(i<text.length&&!found){
                val next=text.indexOf('\n',i).let{if(it<0)text.length else it}
                val line=text.substring(i,next)
                found=(if(tabs)line.trimStart('\t') else line)==end
                i=(next+1).coerceAtMost(text.length)
            }
            if(!found)complete=false
        }
    }
    private fun redirect(){
        val operator=buildString{while(i<text.length&&text[i] in "<>&|"){append(text[i]);i++}}
        if(text.getOrNull(i)=='('){skipGroup('(',')');return}
        val tabs=operator=="<<"&&text.getOrNull(i)=='-'
        if(tabs)i++
        blanks()
        val target=word()
        if(target.isEmpty())complete=false
        else if(operator=="<<")heredocs.addLast(target.replace(Regex("[\\\\'\"]"),"") to tabs)
    }
    /** Arguments of `for`/`select` and everything up to `esac` or `]]` are not commands. */
    private fun skipUntilWord(end:String){
        while(i<text.length){
            blanks()
            if(i>=text.length)break
            if(text[i]=='#'){lineEnd();continue}
            if(meta(text[i])){i++;continue}
            if(word()==end)return
        }
        complete=false
    }
    private fun scan(){
        var command=true
        while(true){
            blanks()
            if(i>=text.length)break
            val c=text[i]
            when{
                c=='\n'->{i++;heredocBodies();command=true}
                c=='#'->lineEnd()
                c=='&'&&text.getOrNull(i+1)=='>'||c=='<'||c=='>'->{redirect();if(!command)started.lastOrNull()?.redirected=true}
                c==';'||c=='|'||c=='&'->{while(i<text.length&&text[i] in ";|&")i++;command=true}
                c==')'->{i++;close(")");command=false}
                c=='('->if(!command){complete=false;skipGroup('(',')')}
                    else if(text.getOrNull(i+1)=='('){skipGroup('(',')');command=false}
                    else{i++;closers.addLast(")")}
                !command->word().let{if(it.isNotEmpty())started.lastOrNull()?.arguments?.add(it) else i++}
                else->command=begin(word())
            }
        }
        if(closers.isNotEmpty()||heredocs.isNotEmpty())complete=false
    }
    /** Handles one word in command position; true when a command is still expected after it. */
    private fun begin(word:String):Boolean{
        when(word){
            "!","time","then","do","else","elif","coproc"->return true
            "if"->{closers.addLast("fi");return true}
            "while","until"->{closers.addLast("done");return true}
            "{"->{closers.addLast("}");return true}
            "for","select"->{closers.addLast("done");while(i<text.length&&text[i]!=';'&&text[i]!='\n')if(text[i]=='(')skipGroup('(',')') else if(meta(text[i]))i++ else word();return true}
            "case"->{skipUntilWord("esac");return false}
            "[["->{skipUntilWord("]]");return false}
            "function"->{blanks();functions+=word();blanks();if(text.startsWith("()",i))i+=2;return true}
            "fi","done","}"->{close(word);return false}
            "in","esac","]]"->{complete=false;return false}
        }
        if(word.isEmpty()){i++;return true}
        if(Regex("[A-Za-z_][A-Za-z0-9_]*(\\[[^]]*])?\\+?=.*",RegexOption.DOT_MATCHES_ALL).matches(word)){
            if(word.endsWith("=")&&text.getOrNull(i)=='(')skipGroup('(',')')
            return true
        }
        val mark=i
        blanks()
        if(text.startsWith("()",i)){i+=2;functions+=word;return true}
        i=mark
        started+=Command(word)
        return false
    }
    companion object { fun read(text:String)=CortexShellText(text).apply{scan()} }
}
