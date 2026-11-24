import org.khronos.webgl.Uint8Array
import org.khronos.webgl.get
import kotlin.js.JsBigInt

// Independent sources for expected values: JS's own `BigInt` and `TextEncoder`.
internal val bigIntOf: (String) -> JsBigInt = js("(function (s) { return BigInt(s); })")
internal val bigIntToString: (JsBigInt) -> String = js("(function (b) { return b.toString(); })")
internal val utf8Of: (String) -> Uint8Array = js("(function (s) { return new TextEncoder().encode(s); })")

internal external fun setTimeout(handler: () -> Unit, timeout: Int): Int

internal fun Uint8Array.toList(): List<Int> = List(length) { this[it].toInt() }
internal fun ByteArray.toUnsignedList(): List<Int> = map { it.toInt() and 0xff }
