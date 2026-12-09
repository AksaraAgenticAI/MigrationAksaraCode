package my.aksara.nativeapp.core.linux

/** The exact cache row is captured when opening the menu; controller revalidates it. */
internal data class CortexMessageSelection(
    val slot:CortexSlot,val text:String,val fromUser:Boolean,val status:String?,
    val cacheIndex:Int?,val expectedTurn:CortexNativeTurn?
)
