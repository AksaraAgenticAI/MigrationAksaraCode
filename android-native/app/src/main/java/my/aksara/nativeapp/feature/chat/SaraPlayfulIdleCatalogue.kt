package my.aksara.nativeapp.feature.chat
import kotlin.random.Random

/** UI presentation only; no provider, memory or conversation writes. */
internal class SaraPlayfulIdleCatalogue(private val random:Random=Random.Default) {
    private var previous:String?=null
    fun nextInterval():Long=random.nextLong(10_000L,20_001L)
    fun next():String=EXPRESSIONS.filter{it!=previous}.random(random).also{previous=it}
    companion object {
        fun eligible(allowed:Boolean,visible:Boolean,interactive:Boolean,chat:Boolean,busy:Boolean,blocked:Boolean,loaded:Boolean,resumed:Boolean):Boolean =
            allowed&&visible&&interactive&&chat&&!busy&&!blocked&&loaded&&resumed
        fun nextRoam(previous:Float,random:Random=Random.Default):Float {
            val magnitude=.35f+random.nextFloat()*.55f
            return if(previous>=0f)-magnitude else magnitude
        }
        const val DISPLAY_MS=5_000L
        val EXPRESSIONS=listOf(
            "Hihihi", "Hehehe", "Ehehehe", "Hee~", "Nyenyenye", "Mwehehe", "Hekhek", "Ngehehe", "Hewhew", "Hihi~",
            "Kikiki", "Hihihii~", "Hehehehe", "Mihihi", "Nyehehe", "Wek wek!", "Blehh~", "Huhuhee", "Kekeke", "Hewhehe",
            "Wuuuu!", "Wiuuu~", "Weeee!", "Yippie!", "Wheee~", "Yayyy!", "Whewww!", "Woop woop!", "Wiiii!", "Yuhuuu!",
            "Yahooo!", "Wheeehee!", "Yippeee~", "Woohoo!", "Yeayyy!", "Wiiiiuu~", "Yay yay!", "Tadaa!", "Boing!", "Wheep!",
            "Hiii!", "Psst...", "Hellooo~", "Ahem~", "Peekaboo!", "Cak!", "Oi oi~", "Boo!", "Tok tok~", "Hewooo!",
            "Pssst!", "Hewii~", "Cak cak!", "Hiii hehe", "Knock knock!", "Yoohoo~", "Hai hai!", "Hewlooo", "Alooo~", "Psst hihi",
            "Hmmmm~", "Ehhh?", "Oooo~", "Hehe?", "Hmmm?", "Huhuu~", "Haaa?", "Eh eh~", "Uhhh?", "Oop!",
            "Hmmmph~", "Ooh?", "Hew?", "Nuuu?", "Ehehe?", "Hahaa?", "Hm hm~", "Uwu?", "Owo?", "Eh hee~",
            "Mmmm~", "Lalala~", "Huuuu~", "Zzz...", "Heee~", "Fiuuu~", "Dududu~", "Nanana~", "Mimimi~", "Phew~",
            "Lululu~", "Tututu~", "Hum hum~", "Nini~", "Pipipi~", "Fufufu~", "Yawn~", "Hummm~", "Pupu~", "Lili~"
        )
    }
}
