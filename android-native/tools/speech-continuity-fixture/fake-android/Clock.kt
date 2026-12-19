package android.os
class Bundle(private val words:String?=null){
 fun getStringArrayList(key:String)=words?.let{arrayListOf(it)}
}
class Looper { companion object {fun getMainLooper()=Looper()} }
object Build {object VERSION {const val SDK_INT=35}}
object SystemClock {
 var now=0L
 fun elapsedRealtime()=now
}
class Handler(looper:Looper){
 fun post(task:Runnable)=postDelayed(task,0)
 fun postDelayed(task:Runnable,delay:Long):Boolean {tasks.add(SystemClock.now+delay to task);return true}
 fun removeCallbacks(task:Runnable){tasks.removeAll{it.second===task}}
 companion object {
   val tasks=mutableListOf<Pair<Long,Runnable>>()
   fun advance(by:Long){
     val target=SystemClock.now+by
     while(true){
       val due=tasks.minByOrNull{it.first}?.takeIf{it.first<=target}?:break
       tasks.remove(due);SystemClock.now=due.first;due.second.run()
     }
     SystemClock.now=target
   }
 }
}
