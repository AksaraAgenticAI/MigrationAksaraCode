package my.aksara.nativeapp.feature.explore

import java.math.BigDecimal
import java.math.MathContext
import java.util.Locale

/** Explicit numeric preview only. Imported formulas stay literal and are never
 * executed on opening, exporting, or changing a cell. No scripts, remote links,
 * formula chaining, volatile functions or macro execution. */
internal object OfficeCalculation{
    private val mc=MathContext.DECIMAL64
    fun calculate(expression:String,rows:List<List<String>>):String{
        require(expression.length in 1..1024)
        return Parser(expression.trim().removePrefix("=").uppercase(Locale.ROOT),rows)
            .evaluate().stripTrailingZeros().toPlainString()
    }
    private class Parser(val text:String,val rows:List<List<String>>){
        var i=0
        var visits=0
        var depth=0
        fun evaluate():BigDecimal{
            val result=expr()
            skip();require(i==text.length)
            require(result.precision()-result.scale()<=100&&result.scale()<=100)
            return result
        }
        private fun skip(){while(i<text.length&&text[i].isWhitespace())i++}
        private fun take(c:Char):Boolean{
            skip()
            if(i<text.length&&text[i]==c){i++;return true}
            return false
        }
        private fun expr():BigDecimal{
            require(++depth<=32)
            try{
                var value=term()
                while(true)value=when{
                    take('+')->value.add(term(),mc)
                    take('-')->value.subtract(term(),mc)
                    else->return value
                }
            }finally{depth--}
        }
        private fun term():BigDecimal{
            var value=atom()
            while(true)value=when{
                take('*')->value.multiply(atom(),mc)
                take('/')->value.divide(atom(),mc)
                else->return value
            }
        }
        private fun atom():BigDecimal{
            skip()
            var negative=false
            var signs=0
            while(true){if(take('-'))negative=!negative else if(!take('+'))break;require(++signs<=32)}
            skip()
            val value=when{
                take('(')->expr().also{require(take(')'))}
                i<text.length&&(text[i] in 'A'..'Z'||text[i]=='$')->{
                    val start=i
                    while(i<text.length&&(text[i] in 'A'..'Z'||text[i] in '0'..'9'||text[i]=='$'))i++
                    val name=text.substring(start,i)
                    if(take('('))function(name) else cell(OfficeGrid.address(name))?:BigDecimal.ZERO
                }
                else->{
                    val start=i
                    while(i<text.length&&(text[i] in '0'..'9'||text[i]=='.'))i++
                    require(i>start&&i-start<=64)
                    text.substring(start,i).toBigDecimal(mc)
                }
            }
            return if(negative)value.negate(mc)else value
        }
        private fun address():OfficeGrid.Cell{
            skip();val start=i
            while(i<text.length&&(text[i] in 'A'..'Z'||text[i] in '0'..'9'||text[i]=='$'))i++
            return OfficeGrid.address(text.substring(start,i))
        }
        private fun cell(at:OfficeGrid.Cell):BigDecimal?{
            require(++visits<=10_000)
            val value=rows.getOrNull(at.row)?.getOrNull(at.column).orEmpty().trim()
            if(value.isEmpty())return null
            require(value.length<=64&&value.matches(Regex("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)")))
            return value.toBigDecimal(mc)
        }
        private fun function(name:String):BigDecimal=when(name){
            "ABS"->expr().abs(mc).also{require(take(')'))}
            "ROUND"->{
                val v=expr();require(take(','));val digits=expr().intValueExact()
                require(digits in -20..20&&take(')'));v.setScale(digits,java.math.RoundingMode.HALF_UP)
            }
            else->aggregate(name)
        }
        private fun aggregate(name:String):BigDecimal{
            require(name in setOf("SUM","AVERAGE","MIN","MAX","COUNT","PRODUCT","MEDIAN"))
            val values=mutableListOf<BigDecimal>()
            do{
                val first=address()
                val last=if(take(':'))address()else first
                require(first.row<=last.row&&first.column<=last.column)
                for(row in first.row..last.row)for(col in first.column..last.column)cell(OfficeGrid.Cell(row,col))?.let(values::add)
            }while(take(','))
            require(take(')'))
            return when(name){
                "COUNT"->values.size.toBigDecimal()
                "PRODUCT"->values.fold(BigDecimal.ONE){a,b->a.multiply(b,mc)}
                "MEDIAN"->{val sorted=values.sorted();require(sorted.isNotEmpty());val i=sorted.size/2;if(sorted.size%2==1)sorted[i] else sorted[i-1].add(sorted[i],mc).divide(BigDecimal(2),mc)}
                "SUM"->values.fold(BigDecimal.ZERO){a,b->a.add(b,mc)}
                "AVERAGE"->values.fold(BigDecimal.ZERO){a,b->a.add(b,mc)}.divide(values.size.toBigDecimal(),mc)
                "MIN"->requireNotNull(values.minOrNull())
                else->requireNotNull(values.maxOrNull())
            }
        }
    }
}
