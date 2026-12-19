package android.content
import java.util.concurrent.Executor
open class Context {
 val applicationContext get()=this
 val mainExecutor=Executor{it.run()}
 fun checkSelfPermission(value:String)=0
 fun getSharedPreferences(name:String,mode:Int)=Preferences()
 companion object {const val MODE_PRIVATE=0}
}
class Preferences{
 fun getBoolean(key:String,d:Boolean)=d
 fun edit()=this
 fun putBoolean(k:String,v:Boolean)=this
 fun apply(){}
}
class Intent(action:String){
 private val extras=mutableMapOf<String,Any?>()
 constructor(other:Intent):this(""){extras.putAll(other.extras)}
 fun putExtra(key:String,value:Any?):Intent=apply{extras[key]=value}
 fun putStringArrayListExtra(key:String,value:ArrayList<String>):Intent=putExtra(key,value)
 fun descriptor()=extras["fd"]==true
}
