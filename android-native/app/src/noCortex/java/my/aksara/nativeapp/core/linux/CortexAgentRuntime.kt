package my.aksara.nativeapp.core.linux

import android.content.Context
import java.io.File

internal object CortexAgentRuntime {
    fun installed(context:Context)=false
    fun root(context:Context):File=error("Cortex not included")
    fun home(context:Context):File=error("Cortex not included")
    fun workspace(context:Context):File=error("Cortex not included")
    fun detected(context:Context,id:String)=false
    fun health(context:Context,id:String)="Not Installed"
    fun builder(context:Context,folder:File,command:List<String>):ProcessBuilder=error("Cortex not included")
}
