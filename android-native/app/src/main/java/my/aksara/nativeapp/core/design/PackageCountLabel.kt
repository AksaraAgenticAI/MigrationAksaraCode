package my.aksara.nativeapp.core.design

internal fun packageCountLabel(count:Int?,total:Int):String =
    if(count==null) "Checking" else if(count==total) total.toString() else "$count/$total"
