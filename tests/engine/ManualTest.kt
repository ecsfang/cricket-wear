// Walks through the keystroke examples of the HP-01 owner's handbook (Rev. C, 5/77) and checks the display.
// Every check names the manual page it comes from. Display strings are compared after trimming blanks.
import com.example.hp01.*
import java.time.LocalDateTime

/** A test rig with a controllable wall clock (used for the watch) and stopwatch clock. */
class Rig(start: LocalDateTime = LocalDateTime.of(2026, 12, 1, 3, 0, 25)) {
    var sys: LocalDateTime = start
    var ms = 1_700_000_000_000L
    val st = Hp01State({ sys }, PersistedSettings(), {}, { ms })
    fun k(s: String) = s.forEach { st.press(keyOf(it)) }
    fun adv(sec: Double) {
        val d = (sec * 1000).toLong()
        ms += d
        sys = sys.plusNanos(d * 1_000_000)
        st.tick()
    }
    /** Advances in one-second steps (so that once-per-second dynamic calculations are updated) plus a rest. */
    fun run(sec: Double) {
        var left = sec
        while (left >= 1.0) { adv(1.0); left -= 1.0 }
        if (left > 0.0) adv(left)
    }
    fun d() = st.displayText(sys).trim()
}

var mFail = 0
var mTotal = 0
val mLog = StringBuilder()
fun mcheck(page: String, label: String, got: String, want: String) {
    mTotal++
    val ok = got == want
    if (!ok) mFail++
    val line = (if (ok) "ok   " else "FAIL ") + "p.%-3s %-46s -> '%s'".format(page, label, got) + (if (ok) "" else "   (manual: '$want')")
    println(line); mLog.appendLine(line)
}
fun mflash(page: String, label: String, got: Boolean) {
    mTotal++
    if (!got) mFail++
    val line = (if (got) "ok   " else "FAIL ") + "p.%-3s %-46s -> flashes=%s".format(page, label, got)
    println(line); mLog.appendLine(line)
}

fun runManual() {
    // ---------------- Time (p.12-21) ----------------
    Rig().apply { k("6:30^T"); mcheck("12", "6:30 AM", d(), "6:30 00") }
    Rig().apply { k("6:30p^T"); mcheck("12", "6:30 PM (dot)", d(), "6:30 00.") }
    Rig().apply { k("12:45^p^T"); mcheck("13", "12:45 AM", d(), "12:45 00") }
    Rig().apply { k("6:p^T"); mcheck("13", "6 PM shortcut", d(), "6:00 00.") }
    Rig().apply {
        k("6:p^T"); k("T"); mcheck("14", "T shows 6:00 00.", d(), "6:00 00.")
        k("^."); mcheck("14", "24-hour mode", d(), "18:00 00")
        k("^."); mcheck("14", "back to AM/PM", d(), "6:00 00.")
    }
    Rig().apply {
        k("11:54:12^T"); k("T"); mcheck("15", "11:54 12 (AM)", d(), "11:54 12")
        k("+12="); mcheck("15", "T+12= in 12 h mode (PM dot)", d(), "11:54 12.")
        k("T^."); k("T+12="); mcheck("15", "T+12= in 24 h mode", d(), "23:54 12")
        k("T"); k("^."); mcheck("15", "watch itself unchanged", d(), "11:54 12")
    }
    Rig().apply { k("10:43:00^T"); k("T+9^T"); mcheck("16", "San Francisco -> Geneva (+9 h)", d(), "7:43 00.") }
    Rig().apply { k("4:45:37p^T"); k("T-9^T"); mcheck("16", "Geneva -> San Francisco (-9 h)", d(), "7:45 37") }
    Rig().apply { k("5:45:00p^T"); k("T-2.5^T"); mcheck("17", "SF -> Cook Islands, 2.5 hours", d(), "3:15 00.") }
    Rig().apply { k("5:45:00p^T"); k("T-2:30^T"); mcheck("17", "SF -> Cook Islands, 2:30", d(), "3:15 00.") }
    Rig().apply {
        k("12/1/26^+^D"); k("11:00:00p^T"); k("T+2^T"); k("D"); mcheck("17", "past midnight: date moves on", d(), "12-02-26.")
    }
    Rig().apply {
        k("8:15:47^T"); k("T+7="); mcheck("18", "Munich -> Hong Kong, interval add", d(), "3:15 47.")
        k("T"); mcheck("18", "watch setting not affected", d(), "8:15 47")
    }
    Rig().apply {
        k("210:15+"); mcheck("19", "mean: 210:15", d(), "210:15")
        k("179:46+"); mcheck("19", "mean: + 179:46", d(), "390:01")
        k("201:23+"); mcheck("19", "mean: + 201:23", d(), "591:24")
        k("191:14/"); mcheck("19", "mean: + 191:14", d(), "782:38")
        k("4="); mcheck("19", "mean: / 4 = (decimal hours)", d(), "195.6583")
        k("R"); mcheck("20", "R recalls the answer", d(), "195.6583")
        k("^="); mcheck("20", "decimal hours -> h:min", d(), "195:39")
        k("^/"); mcheck("20", "h:min:s -> decimal hours", d(), "195.65")
    }
    Rig().apply { k("5:36"); mcheck("21", "entry 5:36 (ROM: padded to 05:36)", d(), "05:36"); k("26"); mcheck("21", "correct to 5:26 (last two digits)", d(), "05:26") }
    Rig().apply { k("5:3626"); mcheck("21", ":3626 is recognized as :26", d(), "05:26") }
    Rig().apply { k("5:60="); mflash("21", "60 minutes flashes", st.flashing) }
    Rig().apply { k("5:61+"); mflash("21", "61 seconds field flashes", st.flashing) }

    // ---------------- Alarm (p.22-23) ----------------
    Rig().apply { k("4:15^A"); mcheck("22", "alarm 4:15 AM (dash)", d(), "4:15 00-") }
    Rig().apply { k("4:15p^A"); mcheck("22", "alarm 4:15 PM (dash)", d(), "4:15 00-") }
    Rig().apply { k("T+::10^A"); mcheck("22", "alarm in 10 seconds", d(), "3:00 35-") }
    Rig().apply { k("T+2^A"); mcheck("22", "alarm in 2 hours (T+2 ^A)", d(), "5:00 25-") }
    Rig().apply {
        k("T+2^A"); k("T"); mcheck("23", "T+2 ^A does not set the watch", d(), "3:00 25")
    }
    Rig().apply {
        k("7:15^A"); mcheck("23", "Tuesday: set 7:15 for next day", d(), "7:15 00-")
        k("A^A"); mcheck("23", "A ^A disables", d(), "7:15 00")
        k("A^A"); mcheck("23", "A ^A resets", d(), "7:15 00-")
        k("A-1^A"); mcheck("23", "Thursday: A-1 ^A, an hour earlier", d(), "6:15 00-")
    }

    // ---------------- Timer / stopwatch (p.24-33) ----------------
    Rig().apply { k("S"); mcheck("24", "S displays stopwatch", d(), "00:00.00") }
    Rig().apply {
        k(":2^S"); mcheck("25", ":2 ^S sets 2 minutes", d(), "02:00.00")
        k("S"); adv(0.01); mcheck("25", "start timer", d(), "01:59.99")
    }
    Rig().apply {
        k(":2^S"); k("S"); adv(120.01); mcheck("26", "alarm sounds, stopwatch counts up", d(), "00:00.01")
        mflash("26", "alarm rings at zero", st.ringing)
        adv(0.15); k("S"); mcheck("26", "stop it", d(), "00:00.16")
        k("S"); adv(0.02); mcheck("26", "restart from stopping point", d(), "00:00.18")
        adv(3.45); k("S"); mcheck("26", "stop again", d(), "00:03.63")
        k("R"); mcheck("27", "R resets stopped stopwatch", d(), "00:00.00")
    }
    Rig().apply { k("1:30:00^S"); mcheck("24", "HH:MM:SS timer", d(), "01:30:00") }
    Rig().apply { k("2:25.1^S"); mcheck("24", "MM:SS.CC timer", d(), "02:25.10") }
    Rig().apply {
        // Taking splits (p.27-28)
        k("S"); k("S"); adv(20.52); k("^M"); mcheck("28", "^M stores first split exactly", d(), "00:20.52")
        adv(22.76); k("S"); mcheck("28", "S returns to the running stopwatch", d(), "00:43.28")
        adv(10.04); k("R"); mcheck("28", "R: second split", d(), "00:53.32")
        k("M"); mcheck("28", "M recalls the first split", d(), "00:20.52")
        adv(11.74); k("SS"); mcheck("28", "S S: back to stopwatch and stop", d(), "01:05.06")
    }
    Rig().apply {
        // Inhibiting the continuous display (p.29)
        k("S"); k("S"); adv(65.06); k("S"); mcheck("29", "stopped at 01:05.06", d(), "01:05.06")
        k("R"); mcheck("29", "R resets", d(), "00:00.00")
        k("S"); adv(0.02); mcheck("29", "S starts", d(), "00:00.02")
        k("T"); mcheck("29", "T shows the time", d(), "3:01 30")
        adv(10.0); k("S"); mcheck("29", "S returns to the running stopwatch", d(), "00:10.02")
    }
    Rig().apply {
        // R and S summary table (p.30)
        k("S"); k("S"); adv(5.0); k("R"); adv(5.0)
        mcheck("30", "running: R reads (frozen split)", d(), "00:05.00")
        k("S"); mcheck("30", "S returns to running display", d(), "00:10.00")
        k("S"); mcheck("30", "S stops", d(), "00:10.00")
        k("R"); mcheck("30", "stopped: R resets", d(), "00:00.00")
    }
    Rig().apply {
        // Dynamic calculation: cost of the call (p.31-32)
        k("S"); k("R"); k("S"); adv(0.37); k("*240=")
        run(259.0)
        mcheck("32", "dynamic S x 240 = at 04:19.37", d(), "17.29133")
        k("S"); mcheck("32", "S returns to the timer", d(), "04:19.37")
        k("S"); k("="); mcheck("32", "S stops, = gives the total cost", d(), "17.29133")
    }
    Rig().apply {
        // Decimal hours / minutes / seconds (p.33)
        k("CC"); k("S"); k("R"); k("S"); adv(0.2); k("*1="); run(4.0)
        mcheck("33", "S x 1 = decimal hours at 4.2 s", d(), ".0011667")
    }
    Rig().apply { k("S"); k("S"); adv(26.93); k("S"); k("*60="); mcheck("33", "S x 60 = decimal minutes", d(), ".4488333") }

    // ---------------- Date / calendar (p.34-41) ----------------
    Rig().apply { k("4s1s44^+^D"); mcheck("35", "April 1, 2044 (21st century dot)", d(), "4-01-44.") }
    Rig().apply { k("2s14s78^D"); mcheck("35", "February 14, 1978", d(), "2-14-78") }
    Rig().apply {
        k("2s14s78^D"); k("D")
        k("^."); mcheck("35", "^. swaps month and day", d(), "14-02-78")
        k("^."); k("^."); mcheck("35", "(extra) third press cycles back to M-D-Y", d(), "2-14-78")
    }
    Rig().apply { k("7s5s00^D"); k("D+1="); mcheck("36", "7-05-00 + 1 day (M-D-Y)", d(), "7-06-00") }
    Rig().apply {
        k("D"); k("^."); k("7s5s00^D"); k("D+1="); mcheck("36", "7-05-00 + 1 day (D-M-Y)", d(), "8-05-00")
    }
    Rig().apply { k("7s29s77^D"); k("D+8="); mcheck("37", "July 29, 1977 + 8 days", d(), "8-06-77") }
    Rig().apply { k("3s7s77^D"); k("D-1s21s77="); mcheck("37", "days waited (D - date =)", d(), "45.") }
    Rig().apply { k("3s7s77-1s21s77="); mcheck("37", "days between two typed dates", d(), "45.") }
    Rig().apply { k("7s27s77^s"); mcheck("38", "day of year", d(), "208.") }
    Rig().apply { k("1s1s77"); mcheck("39", "wrong year entered", d(), "1-01-77"); k("8"); mcheck("39", "corrected by keying the last digits", d(), "1-01-78") }
    Rig().apply { k("1s1s778"); mcheck("39", "/778 gives /78", d(), "1-01-78") }
    Rig().apply { k("13s1s76+"); mflash("41", "month 13 flashes", st.flashing) }
    Rig().apply { k("0s1s76+"); mflash("41", "month 0 flashes", st.flashing) }
    Rig().apply { k("1s0s76+"); mflash("41", "day 0 flashes", st.flashing) }
    Rig().apply { k("1s32s76+"); mflash("41", "day 32 flashes", st.flashing) }
    Rig().apply { k("12s31s99^++1="); mflash("41", "past 12-31-99. flashes", st.flashing) }
    Rig().apply { k("1s1s00-1="); mflash("41", "before 1-01-00 flashes", st.flashing) }
    Rig().apply { k("5^:"); mflash("41", "decimal number to day of week flashes", st.flashing) }
    Rig().apply { k("5^s"); mflash("41", "decimal number to day of year flashes", st.flashing) }

    // ---------------- Calculator (p.42-55) ----------------
    Rig().apply { k("148.84"); mcheck("42", "148.84", d(), "148.84"); k("^-"); mcheck("42", "change sign", d(), "-148.84"); k("^-"); mcheck("42", "change sign back", d(), "148.84") }
    Rig().apply { k("12+3="); mcheck("43", "12+3", d(), "15.") }
    Rig().apply { k("12-3="); mcheck("43", "12-3", d(), "9.") }
    Rig().apply { k("12*3="); mcheck("43", "12x3", d(), "36.") }
    Rig().apply { k("12/3="); mcheck("43", "12/3", d(), "4.") }
    Rig().apply { k("12+3="); k("R"); mcheck("43", "R reads the answer again", d(), "15.") }
    Rig().apply { k("24.17+="); mcheck("45", "automatic doubling", d(), "48.34") }
    Rig().apply { k("13^-+="); mcheck("45", "-13 + -13", d(), "-26.") }
    Rig().apply { k("27.63*="); mcheck("45", "automatic squaring", d(), "763.4169") }
    Rig().apply { k("3*==="); mcheck("45", "3^4", d(), "81.") }
    Rig().apply { k("2*====="); mcheck("45", "2^6", d(), "64.") }
    Rig().apply { k("16-4*3+1="); mcheck("46", "3(16-4)+1", d(), "37.") }
    Rig().apply { k("50-14/12*2="); mcheck("46", "2(50-14)/12", d(), "6.") }
    Rig().apply {
        k("2*3^M"); mcheck("47", "(2x3)+(4x5): first part stored", d(), "6.")
        k("4*5+"); mcheck("47", "second expression", d(), "20.")
        k("M"); mcheck("47", "recall and add memory", d(), "6.")
        k("="); mcheck("47", "final answer", d(), "26.")
    }
    Rig().apply {
        k("17-12*4^M"); mcheck("48", "(17-12)x4 stored", d(), "20.")
        k("10-5/M"); mcheck("48", "10-5 then recall", d(), "20.")
        k("^*"); mcheck("48", "exchange numerator/denominator", d(), "5.")
        k("="); mcheck("48", "answer", d(), "4.")
    }
    Rig().apply {
        k("CC"); k("96*.3886="); mcheck("49", "96 marks in U.S. $", d(), "37.3056")
        k("346="); mcheck("49", "346 marks", d(), "134.4556")
        k("43="); mcheck("49", "43 marks", d(), "16.7098")
    }
    Rig().apply {
        k("96*1.8505="); mcheck("49", "96 marks in francs", d(), "177.648")
        k("346="); mcheck("49", "346 marks in francs", d(), "640.273")
        k("43="); mcheck("49", "43 marks in francs", d(), "79.5715")
    }
    Rig().apply { k("675*14%="); mcheck("50", "14% of 675", d(), "94.5") }
    Rig().apply { k("114^-*30%="); mcheck("50", "30% of -114", d(), "-34.2") }
    Rig().apply {
        k("8550+5%"); mcheck("51", "sales tax", d(), "427.5")
        k("="); mcheck("51", "net amount", d(), "8977.5")
    }
    Rig().apply {
        k("8550-10%"); mcheck("51", "10% discount", d(), "855.")
        k("="); mcheck("52", "discounted price", d(), "7695.")
        k("+5%"); mcheck("52", "sales tax on it", d(), "384.75")
        k("="); mcheck("52", "net amount", d(), "8079.75")
    }
    Rig().apply { k("64/340%="); mcheck("52", "64 is what percentage of 340", d(), "18.82353") }
    Rig().apply {
        k("1500+5200+2000^M"); mcheck("53", "portfolio total", d(), "8700.")
        k("1500/M%="); mcheck("53", "% Congruent Computers", d(), "17.24138")
        k("5200/M%="); mcheck("53", "% Flickering Films", d(), "59.77011")
        k("2000/M%="); mcheck("53", "% Raucous Records", d(), "22.98851")
    }
    Rig().apply { k("21.3157832"); mcheck("54", "cut off to seven digits", d(), "21.31578") }
    Rig().apply { k(".05*=="); mcheck("54", ".05^3", d(), ".000125") }
    Rig().apply { k(".05*==="); mcheck("54", ".05^4 scientific notation", d(), "6.25 -06") }
    Rig().apply { k("9999999*9999999*=============="); mcheck("55", "overflow shows 9.999 99", d(), "9.999 99"); mflash("55", "overflow flashes", st.flashing) }
    Rig().apply { k(".0000001*==============="); mcheck("55", "underflow shows zero", d(), "0."); mflash("55", "underflow does not flash", !st.flashing) }

    // ---------------- Applications (p.56-71) ----------------
    Rig().apply { k("67.83+15%"); mcheck("56", "gratuity", d(), "10.1745"); k("="); mcheck("56", "total bill", d(), "78.0045") }
    Rig().apply {
        k("330^M"); mcheck("56", "$330 deposit", d(), "330.")
        k("M-100^M"); mcheck("57", "$100 check", d(), "230.")
        k("M-67.95^M"); mcheck("57", "$67.95 check", d(), "162.05")
    }
    Rig().apply {
        k("S"); k("R"); k("S"); adv(15.0); k("S"); mcheck("57", "pulse: 15 seconds", d(), "00:15.00")
        k("19*4="); mcheck("57", "19 beats x 4", d(), "76.")
    }
    Rig().apply {
        k("3:p^A"); mcheck("58", "alarm 3 PM", d(), "3:00 00-")
        k("2:^S"); mcheck("58", "timer 2 hours", d(), "02:00:00")
        k("S"); adv(1.0); mcheck("58", "timer decrementing", d(), "01:59:59")
        adv(7199.0); mflash("58", "timer alarm sounds at zero", st.ringing)
    }
    Rig().apply {
        k("2:25.1^S"); mcheck("59", "record time", d(), "02:25.10")
        k("S"); adv(0.01); mcheck("59", "start timer", d(), "02:25.09")
        adv(145.1); mflash("59", "alarm sounds at the record time", st.ringing)
        adv(4.36 - 0.0); k("S"); mcheck("60", "challenger finishes", d(), "00:04.37")
    }
    Rig().apply {
        // Lap times (p.60-62)
        k("CC-="); k("S"); k("R"); k("S"); adv(27.29); k("R")
        mcheck("61", "first split", d(), "00:27.29")
        k("^*="); mcheck("61", "time of first lap", d(), "-00:27.29")
        k("S"); adv(0.0); mcheck("61", "back to running stopwatch", d(), "00:27.29")
    }
    Rig().apply {
        k("CC-="); k("S"); k("R"); k("S"); adv(27.29); k("R"); k("^*="); k("S"); adv(6.06)
        mcheck("61", "running stopwatch after 6.06 s", d(), "00:33.35")
        adv(23.24); k("R"); mcheck("61", "second split", d(), "00:56.59")
        k("^*"); mcheck("61", "observe first lap time", d(), "00:27.29")
        k("="); mcheck("61", "time of second lap", d(), "-00:29.30")
    }
    Rig().apply { k("40/1.609344^M"); mcheck("62", "km to miles stored in M", d(), "24.85485") }
    Rig().apply {
        k("40/1.609344^M"); k("T+:7:15^A"); mcheck("62", "alarm in 7:15", d(), "3:07 40-")
        k("S"); k("R"); k("S"); adv(0.2); k("*M="); run(100.0)
        mcheck("63", "odometer reading (dynamic S x M)", d().take(5), ".6917")
    }
    Rig().apply { k("4.3/"); k("1.609344/"); mcheck("64", "km to miles", d(), "2.671896"); k(":6:37="); mcheck("64", "average speed (mph), last digit may differ", d().dropLast(1), "24.2287") }
    Rig().apply {
        k("7:05:21^T"); k("CC"); k("45/140="); mcheck("64", "decimal hours to destination", d(), ".3214286")
        k("^="); mcheck("64", "converted to MM:SS.CC", d(), "19:17.14")
        k("^S"); mcheck("64", "set timer", d(), "19:17.14")
        k("S+T="); mcheck("65", "time of arrival (S + T =)", d(), "7:24 38")
    }
    Rig().apply {
        k("CC"); k("45/140="); k("^="); k("^S"); k("S"); adv(0.01); k("*140=")
        run(4.0); mcheck("65", "dynamic miles to destination (timer x 140)", d().take(5), "44.84")
    }
    Rig().apply { k("S"); k("R"); k("S"); adv(6.27); k("S"); k("*770="); mcheck("68", "thunder: miles (ROM: ...084, manual prints ...083)", d(), "1.341084") }
    Rig().apply { k("S"); k("R"); k("S"); adv(6.27); k("S"); k("*1240="); mcheck("68", "thunder: kilometers", d(), "2.159667") }
    Rig().apply {
        k("10s15s76^D"); k("CC"); k("D-"); k("4s15s55^M"); mcheck("71", "days since birth (stored)", d(), "7854.")
        k("/23="); mcheck("71", "physical cycle", d(), "341.4783")
        k("M/28="); mcheck("71", "sensitivity cycle", d(), "280.5")
        k("M/33="); mcheck("71", "cognitive cycle", d(), "238.")
    }
    Rig().apply { k("10*2.54="); mcheck("66", "inches to centimeters", d(), "25.4") }
    Rig().apply { k("5*1.609344="); mcheck("66", "miles to kilometers", d(), "8.04672") }
    Rig().apply { k("212-32/1.8="); mcheck("66", "degrees F to C", d(), "100.") }
    Rig().apply { k("100*1.8+32="); mcheck("66", "degrees C to F", d(), "212.") }

    println("\nMANUAL: $mTotal checks, $mFail deviations")
}
