// Minimal stand-ins for the Compose runtime state API, so that Hp01Model.kt can be compiled and
// tested on the JVM without Android or Compose.
package androidx.compose.runtime
import kotlin.reflect.KProperty
class MutableState<T>(var value: T)
fun <T> mutableStateOf(v: T) = MutableState(v)
operator fun <T> MutableState<T>.getValue(t: Any?, p: KProperty<*>): T = value
operator fun <T> MutableState<T>.setValue(t: Any?, p: KProperty<*>, v: T) { value = v }
class MutableIntState(var v: Int)
fun mutableIntStateOf(v: Int) = MutableIntState(v)
operator fun MutableIntState.getValue(t: Any?, p: KProperty<*>) = v
operator fun MutableIntState.setValue(t: Any?, p: KProperty<*>, x: Int) { v = x }
