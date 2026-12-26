package my.aksara.nativeapp.core.storage

private const val HEX="0123456789abcdef"

/** Lower-case hexadecimal. Every stored turn is addressed by such a digest, so it is written without a formatter. */
internal fun ByteArray.hex():String {
    val text=CharArray(size*2)
    forEachIndexed{index,byte->
        val value=byte.toInt() and 0xff
        text[index*2]=HEX[value ushr 4]
        text[index*2+1]=HEX[value and 0x0f]
    }
    return String(text)
}
