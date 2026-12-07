// Standalone tests for the calculator engine and the key handling (no Android needed).
// Run with tests/engine/run.sh. The examples come from the HP-01 owner's handbook and patent US4158285.
import com.example.hp01.*
import java.time.LocalDateTime

var failures = 0
fun keyOf(c: Char): KeyDef {
    val id = when (c) { '*' -> "x"; '/' -> "div"; 's' -> "/"; else -> c.toString() }
    for (row in KeyLayout.rows) for (k in row) if (k.id == id) return k
    error("no key $c")
}
val FIXED: LocalDateTime = LocalDateTime.of(2026, 12, 1, 3, 0, 25)
fun run(seq: String): Hp01State { val s = Hp01State({ FIXED }); seq.forEach { s.press(keyOf(it)) }; return s }
fun disp(s: Hp01State) = s.displayText(LocalDateTime.of(2026, 12, 1, 3, 0, 25))
fun check(seq: String, expected: String) {
    val got = disp(run(seq))
    val ok = got == expected
    if (!ok) failures++
    println((if (ok) "ok   " else "FAIL ") + "%-22s -> '%s'".format(seq, got) + (if (ok) "" else "   expected '$expected'"))
}
fun <T> run(f: () -> T): T = f()
fun main() {
    // basic arithmetic (manual p.42)
    check("12+3=", "15."); check("12-3=", "9."); check("12*3=", "36."); check("12/3=", "4.")
    check("14884", "14884.") // the original shows a trailing point while keying integers
    check("148.84", "148.84")
    check("5^-", "-5.")
    // automatic doubling / squaring / power
    check("24.17+=", "48.34"); check("13^-+=", "-26.")
    check("27.63*=", "763.4169")
    check("3*===", "81.")
    // chain calculations
    check("16-4*3+1=", "37.")
    check("2+3*4=", "20.")
    // memory with shifted M (manual p.46)
    check("2*3^M", "6."); check("2*3^M4*5=+M=", "26.")
    // exchange (manual p.48): (17-12)x4 / (10-5)
    check("17-12*4^M10-5/M", "20."); check("17-12*4^M10-5/M^*", "5."); check("17-12*4^M10-5/M^*=", "4.")
    // automatic constant (manual p.49)
    check("96*.3886=", "37.3056"); check("96*.3886=346=", "134.4556"); check("96*.3886=346=43=", "16.7098")
    // percent (manual p.50)
    check("675*14%=", "94.5"); check("114^-*30%=", "-34.2")
    check("8550+5%", "427.5"); check("8550+5%=", "8977.5")
    check("64/340%", "3.4") // after % the original shows the percentage as a fraction; "=" completes it
    check("64/340%=", "18.82353")
    // display formatting (manual p.54)
    check("21.3157832", "21.31578")
    check(".05*==", ".000125"); check(".05*===", "6.25 -06")
    check("9999999*10=", "1.    08")
    check("1/3=", ".3333333")
    check("0.1+0.2=", ".3")
    // clearing
    check("5+3C", "0."); check("5+3CC", "0."); check("5+C", "0."); check("123C", "0."); check("123CC", "0.")
    // overflow / error
    check("5/0=", "0.") // original: division by zero shows 0, flashing
    check("9999999*9999999=*9999999=*9999999=*9999999=*9999999=*9999999=*9999999=*9999999=*9999999=*9999999=*9999999=*9999999=*9999999=*9999999=*9999999=", "9.999 99")
    // display cells: every string the engine can produce must fit the 8 cells without cutting characters
    for (t in listOf("6.25 -06", "-6.253-12", "1.    08", "-1.    08", "-148.84", "-.000125", "9.999 99", "1234567.", "-1234567.")) {
        val n = t.length
        val cells = parseCells(t)
        val ok = cells.size == 9 && n <= 9
        if (!ok) failures++
        println((if (ok) "ok   " else "FAIL ") + "cells('$t') uses $n of 9")
    }
    // ---- step 2: typed values (patent examples) ----
    check("12:", "12:00"); check("12:34:55", "12:34:55"); check("12345:12", "12345:12")
    check(":23:45+", "23:45.00"); check("::10+", "00:10.00"); check(":5.6+", "00:05.60"); check("12:34+", "12:34:00")
    check("23:45.+", "23:45.00"); check("100:+", "100:00")
    check("52:63942", "52:42")  // digits after a colon: only the last two count
    check("1s1s76+", " 1-01-76 "); check("11s23s81+", "11-23-81 "); check("2s29s77+", " 3-01-77 ")
    check("12s26s76^+", "12-26-76."); check("13s5s76+", "0.")  // month 13 is rejected, X stays 0
    check("T", " 3:00 25 "); check("T^.", "03:00 25 "); check("T^.^.", " 3:00 25 ")
    check("D", "12-01-26."); check("D^.", " 1-12-26."); check("D^.^.", "26-12-01."); check("D^.^.^.", "12-01-26.")
    // Y-M-D (an addition, not in the original): display, entry and arithmetic
    check("D^.^.+30=", "26-12-31."); check("D^.^.+31=", "27-01-01.")
    check("D^.^.76s12s26^D", "76-12-26 "); check("D^.^.76s12s26+", "76-12-26 ")
    check("D^.^.76s12s26+1=", "76-12-27 "); check("D^.^.76s13s26+", "26-12-01.")  // month 13 is rejected, X keeps the date
    check("D^.^.76s12s26^D^.", "12-26-76 ")
    check("T+:10=", " 3:10 25 "); check("T+3=", " 6:00 25 "); check("T-:10=", " 2:50 25 ")
    check("10:30:15^T", "10:30 15 "); check("3:15p^T", " 3:15 25.".replace("25.", "00."))
    check("12:00:00^p^T", "12:00 00 "); check("3:15^p^T", " 3:15 00 ")
    check("12s26s76^D", "12-26-76 "); check("T+48^TD", "12-03-26.")
    check("7:30^A", " 7:30 00-"); check("7:30^A^A", " 7:30 00 "); check("7:30p^A", " 7:30 00-")
    check("T^/", "3.006944"); check("3.5^=", "03:30:00"); check("3:30^/", "3.5")
    check("12s26s76^:", "7."); check("7s27s77^s", "208."); check("12s26s76-1s1s76=", "360.")
    check("1:30+:45=", "02:15:00"); check("1:30*2=", "3.")  /* interval x number = decimal hours (handbook p.98) */; check("1:30/:30=", "3.")
    check("1:30-:45=", "45:00.00"); check("T-T=", "00:00.00")
    check("D+30=", "12-31-26."); check("D+31=", " 1-01-27.")
    check("1:30^-+:10=", "-01:20:00")
    check("3.5+1:30=", "05:00:00")
    check("5s", "5-00")  // a slash after one digit starts a date entry
    run("T+T=").let { println("T+T flashing=${it.flashing}"); if (!it.flashing) failures++ }
    run("5^T").let { println("5^T flashing=${it.flashing}"); if (!it.flashing) failures++ }
    run("1:30^D").let { println("interval^D flashing=${it.flashing}"); if (!it.flashing) failures++ }
    // alarm ringing
    run { var cur = FIXED; val s = Hp01State({ cur })
        fun k(q: String) = q.forEach { s.press(keyOf(it)) }
        k("3:00:30^A"); s.tick(); cur = FIXED.plusSeconds(6)
        val fired = s.tick(); println("alarm fired=$fired ringing=${s.ringing}"); if (!fired || !s.ringing) failures++
        println("again=" + s.tick()); if (s.tick()) failures++
        k("A"); println(s.displayText(cur)); if (s.displayText(cur) != " 3:00 30 ") failures++ }
    // ---- step 3: stopwatch, timer, splits, dynamic calculations ----
    run { var ms = 1_700_000_000_000L; val st = Hp01State({ FIXED }, PersistedSettings(), {}, { ms })
        fun k(q: String) = q.forEach { st.press(keyOf(it)) }
        fun adv(sec: Double) { ms += (sec * 1000).toLong(); st.tick() }
        fun d() = st.displayText(FIXED)
        fun eq(label: String, got: String, want: String) { val ok = got == want; if (!ok) failures++; println((if (ok) "ok   " else "FAIL ") + "$label -> '$got'" + (if (ok) "" else " expected '$want'")) }
        k("S"); eq("sw shown", d(), "00:00.00")
        k("S"); adv(3.63); eq("sw running", d(), "00:03.63")
        k("S"); adv(5.0); eq("sw stopped", d(), "00:03.63")
        k("S"); adv(1.0); eq("sw restarted", d(), "00:04.63")
        k("R"); adv(5.0); eq("split frozen", d(), "00:04.63")
        k("S"); eq("split released", d(), "00:09.63")
        k("S"); k("R"); eq("reset", d(), "00:00.00")
        // timer
        k(":2^S"); eq("timer loaded (manual p.25)", d(), "02:00.00")
        k("S"); ms += 4; eq("timer started (manual p.25)", d(), "01:59.99")
        k("S"); k("R"); eq("timer reset", d(), "00:00.00")
        k(":2:00^S"); eq("timer loaded", d(), "02:00.00")
        k("S"); ms += 4; eq("timer started", d(), "01:59.99")
        adv(119.0); eq("timer almost out", d(), "00:00.99")
        adv(1.05); eq("timer expired", d(), "00:00.05"); if (!st.ringing) { failures++; println("FAIL timer should ring") }
        k("S"); k("R"); k("0^S"); eq("zero clears", d(), "00:00.00")
        k("5^S"); if (!st.flashing) { failures++; println("FAIL 5^S should blink") }
    }
    run { var ms = 1_700_000_000_000L; val st = Hp01State({ FIXED }, PersistedSettings(), {}, { ms })
        fun k(q: String) = q.forEach { st.press(keyOf(it)) }
        fun adv(sec: Double) { ms += (sec * 1000).toLong(); st.tick() }
        fun d() = st.displayText(FIXED)
        fun eq(label: String, got: String, want: String) { val ok = got == want; if (!ok) failures++; println((if (ok) "ok   " else "FAIL ") + "$label -> '$got'" + (if (ok) "" else " expected '$want'")) }
        k("SS"); adv(10.0); k("*3="); eq("S*3= now (decimal hours)", d(), ".0083333")
        adv(2.0); eq("dynamic after 2 s", d(), ".01")
        k("C")
        adv(5.0); eq("dynamic ended by key", d(), "0.")
        k("S"); k("^/"); eq("S to decimal hours", d(), ".0047222")
        adv(24.0); eq("decimal hours dynamic", d(), ".0113889")
        k("*60="); adv(24.0); println("hours*60 dynamic: " + d())
        // memory is saved to the settings
    }
    run { val set = PersistedSettings(); val st = Hp01State({ FIXED }, set, {}, { 1L }); "3+4^M".forEach { st.press(keyOf(it)) }
        println("memory saved: ${set.memV}"); if (set.memV != 7.0) failures++ }
    val st = run("5/0="); println("flashing after 5/0=: ${st.flashing}")
    runManual(); failures += mFail
    println(if (failures == 0) "ALL PASSED" else "$failures FAILED")
    if (failures != 0) kotlin.system.exitProcess(1)
}
