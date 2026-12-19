package androidx.compose.runtime
import kotlin.reflect.KProperty
class State<T>(var value:T)
fun <T> mutableStateOf(value:T)=State(value)
fun mutableFloatStateOf(value:Float)=State(value)
operator fun <T> State<T>.getValue(o:Any?,p:KProperty<*>)=value
operator fun <T> State<T>.setValue(o:Any?,p:KProperty<*>,v:T){value=v}
