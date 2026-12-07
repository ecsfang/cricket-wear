// Reads key sequences (one per line) from stdin, runs each on a fresh engine and prints the display.
// Used to compare CalcEngine with the original microcode (tests/rom).
import com.example.hp01.*
import java.time.LocalDateTime

fun keyOf(c: Char): KeyDef {
    val id = when (c) { '*' -> "x"; '/' -> "div"; 's' -> "/"; else -> c.toString() }
    for (row in KeyLayout.rows) for (k in row) if (k.id == id) return k
    error("no key $c")
}

fun main() {
    val start = LocalDateTime.of(2026, 12, 1, 3, 0, 25)
    while (true) {
        val line = readLine() ?: break
        val st = Hp01State({ start }, PersistedSettings(), {}, { 1_700_000_000_000L })
        line.forEach { st.press(keyOf(it)) }
        println(st.displayText(start).trim())
    }
}
