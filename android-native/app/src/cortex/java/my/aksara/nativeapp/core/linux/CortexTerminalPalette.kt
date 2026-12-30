package my.aksara.nativeapp.core.linux

import com.termux.terminal.TextStyle
import kotlin.math.pow
import java.util.WeakHashMap

/** Theme defaults for the pinned Termux emulator, separate from PTY data and
 * explicit RGB/ANSI or OSC colours requested by terminal applications. */
internal object CortexTerminalPalette {
    const val SIGNATURE_INDEX = 88
    const val STATUS_INDEX = 124

    data class Appearance(val theme:String,val foreground:Int,val signature:Int)

    fun signatureColor(theme:String,wallpaperLuminance:Float):Int=when{
        theme=="light"->0xFF155D55.toInt()
        theme=="dark"->0xFF9BE3D6.toInt()
        wallpaperLuminance>.5f->0xFFB3001B.toInt()
        else->0xFFFF6B6B.toInt()
    }

    fun appearance(theme:String,foreground:Int,wallpaperLuminance:Float)=Appearance(
        theme,foreground,signatureColor(theme,wallpaperLuminance)
    )

    private fun luminance(color:Int):Double {
        fun channel(shift:Int):Double {
            val value=((color ushr shift) and 255)/255.0
            return if(value<=.04045)value/12.92 else ((value+.055)/1.055).pow(2.4)
        }
        return .2126*channel(16)+.7152*channel(8)+.0722*channel(0)
    }
    private fun contrast(a:Int,b:Int):Double {
        val x=luminance(a)+.05
        val y=luminance(b)+.05
        return maxOf(x,y)/minOf(x,y)
    }

    /** The default background is transparent on the mounted view but still
     * used by Termux's inverse cells and block-cursor text. Pick its existing
     * light/dark counterpart from the actual resolved foreground. */
    fun defaultBackground(foreground:Int):Int {
        val light=0xFFF5F1EB.toInt()
        val dark=0xFF101010.toInt()
        return if(contrast(foreground,light)>=contrast(foreground,dark))light else dark
    }

    /**
     * Termux v0.118.0 public palette API (6e2689f55295fa444be8ac8592c527c2c5ef3253):
     * TerminalColors.reset(index/all) copies COLOR_SCHEME.mDefaultColors.
     * Track distinguishable OSC overrides per emulator, even if a later host
     * theme temporarily matches their colour. A changed program value equal
     * to the current default means reset/default ownership. The upstream API
     * does not identify an OSC index when a command sets its current value;
     * such no-change commands are ambiguous, so previously known ownership
     * is retained. Direct RGB cells and unmanaged palette slots are untouched.
     * Weak keys avoid extending the lifetime of a closed emulator. Main only.
     */
    class Owner {
        private data class Ownership(val previous:IntArray,val explicit:BooleanArray)
        private val sessions=WeakHashMap<IntArray,Ownership>()

        fun observe(defaults:IntArray,colors:IntArray) {
            val existing=sessions[colors]
            if(existing==null){
                sessions[colors]=Ownership(colors.copyOf(),BooleanArray(colors.size){colors[it]!=defaults[it]})
                return
            }
            colors.indices.forEach{index->
                if(colors[index]!=existing.previous[index]){
                    existing.explicit[index]=colors[index]!=defaults[index]
                    existing.previous[index]=colors[index]
                }
            }
        }

        fun apply(defaults:IntArray,live:List<IntArray>,appearance:Appearance) {
            live.forEach{observe(defaults,it)}
            val palette=if(appearance.theme=="light")intArrayOf(0xFF211E1B.toInt(),0xFF972D35.toInt(),0xFF176B43.toInt(),0xFF725222.toInt(),0xFF254C91.toInt(),0xFF79407D.toInt(),0xFF155D55.toInt(),0xFF514A43.toInt(),0xFF5C554D.toInt(),0xFFAD303A.toInt(),0xFF176B43.toInt(),0xFF725222.toInt(),0xFF254C91.toInt(),0xFF79407D.toInt(),0xFF155D55.toInt(),0xFF211E1B.toInt())
                // Existing wallpaper/Dark ANSI swatches from post-build #754;
                // preserve them rather than recolouring explicit terminal output.
                else intArrayOf(0xFFC2C9D2.toInt(),0xFFF7B7B3.toInt(),0xFFA3EBC4.toInt(),0xFFFFD2B8.toInt(),0xFFB9D3F6.toInt(),0xFFE0C2E4.toInt(),0xFF9BE3D6.toInt(),0xFFE6ECF2.toInt(),0xFFCAD2DC.toInt(),0xFFFFC4C0.toInt(),0xFFB8F2D2.toInt(),0xFFFFDDC8.toInt(),0xFFC9DEFA.toInt(),0xFFEAD2EE.toInt(),0xFFB2EEE4.toInt(),0xFFFFFFFF.toInt())
            fun update(index:Int,new:Int){
                val previous=defaults[index]
                if(previous==new)return
                live.forEach{ colors ->
                    val ownership=sessions.getValue(colors)
                    if(!ownership.explicit[index] && colors[index]==previous){
                        colors[index]=new
                        ownership.previous[index]=new
                    }
                }
                defaults[index]=new
            }
            palette.forEachIndexed(::update)
            update(SIGNATURE_INDEX,appearance.signature)
            update(STATUS_INDEX,if(appearance.theme=="light"||appearance.theme=="dark")palette[2] else appearance.signature)
            update(TextStyle.COLOR_INDEX_FOREGROUND,appearance.foreground)
            update(TextStyle.COLOR_INDEX_BACKGROUND,defaultBackground(appearance.foreground))
            update(TextStyle.COLOR_INDEX_CURSOR,appearance.foreground)
        }

        /** A program can set its own default background via OSC 11. Only the
         * wallpaper's theme default remains transparent; reset restores wallpaper. */
        fun viewBackground(defaults:IntArray,current:IntArray?):Int {
            if(current==null)return 0
            observe(defaults,current)
            val index=TextStyle.COLOR_INDEX_BACKGROUND
            return if(sessions.getValue(current).explicit[index])current[index] else 0
        }
    }
}
