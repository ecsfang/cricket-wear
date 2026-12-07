package com.example.hp01

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

enum class Op { ADD, SUB, MUL, DIV }

/** Text shown on overflow (the real display flashes it). */
const val OVERFLOW_TEXT = "9.999 99"

/**
 * The four kinds of data of the HP-01 (patent US4158285):
 * DEC = decimal number, INT = time interval (seconds), TOD = time of day (seconds),
 * DATE = date (days since 1900-01-01).
 */
enum class VType { DEC, INT, TOD, DATE }

/**
 * A typed number. [live] marks a running register (the time or date "now", or the stopwatch): it is read
 * at the moment a calculation is performed, not when the key was pressed.
 * A TOD value is not wrapped to 24 h, so that "T + 48 hours" can move the date.
 */
data class Value(val type: VType, val v: Double = 0.0, val live: Boolean = false)

/** The watch register as seen by the calculator. */
interface WatchClock {
    /** Seconds since midnight, with fractions. */
    fun timeOfDay(): Double

    /** Whole days since 1900-01-01. */
    fun dayNumber(): Long

    /** The stopwatch register, in seconds. */
    fun stopwatch(): Double = 0.0
}

/** Display options that the user can toggle. The watch wakes up in 12 h, month-day-year mode. */
/**
 * Order of the date fields. MDY and DMY are the two formats of the original HP-01;
 * YMD (ISO-like) is an addition of this emulator.
 */
enum class DateOrder {
    MDY, DMY, YMD;

    /** Next format in the cycle that shifted "." steps through. */
    fun next(): DateOrder = entries[(ordinal + 1) % entries.size]
}

class DisplayFormat(var twentyFour: Boolean = false, var dateOrder: DateOrder = DateOrder.MDY)

private val EPOCH: LocalDate = LocalDate.of(1900, 1, 1)
private val LAST_DATE: LocalDate = LocalDate.of(2099, 12, 31)
val MAX_DATE_DAY: Long = ChronoUnit.DAYS.between(EPOCH, LAST_DATE)

/** Largest time interval: 99999 h 59 min. */
const val MAX_INTERVAL_SECONDS = 99999.0 * 3600.0 + 59.0 * 60.0

fun dayNumberOf(date: LocalDate): Long = ChronoUnit.DAYS.between(EPOCH, date)

fun dateOfDay(day: Long): LocalDate = EPOCH.plusDays(day.coerceIn(0L, MAX_DATE_DAY))

/** Time entry with colons: "12:34:55", "12345:12" or "23:45.60" (minutes, seconds, hundredths). */
private class TimeEntry(val pre: String) {
    /** 1 = after the first colon, 2 = after the second colon, 3 = after the decimal point. */
    var stage = 1
    var b = 0
    var c = 0
    val frac = StringBuilder()

    private val p: Long get() = pre.toLongOrNull() ?: 0L

    /** Digits after a colon behave like a two-digit field: only the last two are kept. */
    fun digit(d: Int) {
        when (stage) {
            1 -> b = (b * 10 + d) % 100
            2 -> c = (c * 10 + d) % 100
            else -> if (frac.length < 2) frac.append(d)
        }
    }

    fun seconds(): Double = when (stage) {
        1 -> p * 3600.0 + b * 60.0
        2 -> p * 3600.0 + b * 60.0 + c
        else -> p * 60.0 + b + (frac.toString().padEnd(2, '0').toInt() / 100.0)
    }

    fun valid(): Boolean = when (stage) {
        1 -> b < 60
        2 -> b < 60 && c < 60
        else -> p < 60 && b < 60
    }

    /** As the original shows it while keying: hours and minutes padded to two digits, fraction digits as typed. */
    fun text(): String = when (stage) {
        1 -> "%02d:%02d".format(p, b)
        2 -> "%02d:%02d:%02d".format(p, b, c)
        else -> "%02d:%02d.%s".format(p, b, frac.toString())
    }
}

/** Date entry with slashes: "1/1/76". The first field is the month (the day in D-M-Y mode, the year in Y-M-D mode). */
private class DateEntry(val first: String) {
    var stage = 1
    var b = 0
    var c = 0

    fun digit(d: Int) {
        if (stage == 1) b = (b * 10 + d) % 100 else c = (c * 10 + d) % 100
    }

    fun text(): String {
        val f = first.toIntOrNull() ?: 0
        return if (stage == 1) "%d-%02d".format(f, b) else "%d-%02d-%02d".format(f, b, c)
    }
}

/**
 * Calculator core of the HP-01, following the owner's guide and the patent.
 *
 * Three registers: X (first operand, later the result), F (operator) and Y (second operand).
 * Pressing an operator stores it in F and copies X into Y, which is what gives automatic doubling
 * and squaring. "=" computes X F Y and leaves F and Y alone, which gives the automatic constant
 * and repeated powers. Values are typed (see [VType]) and the result type follows the
 * operand/operator matrix of the patent. Pure Kotlin on purpose, so it can be unit tested.
 */
class CalcEngine(
    private val clock: WatchClock = object : WatchClock {
        override fun timeOfDay() = 0.0
        override fun dayNumber() = 0L
    },
    private val fmt: DisplayFormat = DisplayFormat(),
) {
    enum class Phase { ENTER_X, OP_PENDING, ENTER_Y, RESULT }

    var x = Value(VType.DEC)
        private set
    var y = Value(VType.DEC)
        private set
    var f: Op? = null
        private set
    var memory = Value(VType.DEC)
    var phase = Phase.ENTER_X
        private set

    /**
     * Set by a rejected key (wrong data type, bad time...) and by overflow. The display blinks until
     * the next key; the keyboard stays active and the displayed data is still usable (patent).
     */
    var blink = false
        private set

    val flash: Boolean get() = blink

    private val entry = StringBuilder()
    private var entryNegative = false
    private var timeEntry: TimeEntry? = null
    private var dateEntry: DateEntry? = null
    private var dateCenturyAdd = 0

    /** Value to show instead of a register, set by the percent key. Cleared by every other key. */
    private var shown: Double? = null

    /** Raw text to show instead of a register (error displays of the original microcode). */
    private var shownRaw: String? = null

    /** After C in the second operand the display reads 0 although the pending operation is kept. */
    private var clearedDisplay = false
    private var prevClearedDisplay = false

    /** After a division by zero the next operator key is ignored (the pending division stays). */
    private var holdOp = false

    private fun begin() {
        shown = null
        shownRaw = null
        blink = false
        prevClearedDisplay = clearedDisplay
        clearedDisplay = false
    }

    /** A time entry with minutes or seconds of 60 or more is refused: the display flashes and the entry stays. */
    private fun entryRejected(): Boolean {
        val te = timeEntry ?: return false
        if (te.valid() || (phase != Phase.ENTER_X && phase != Phase.ENTER_Y)) return false
        blink = true
        return true
    }

    private fun hasEntry() = entry.isNotEmpty() || timeEntry != null || dateEntry != null

    /** Marks the current key as rejected: the display blinks and nothing else changes. */
    fun softError() {
        blink = true
    }

    // ---- Entry keys ---------------------------------------------------------------

    fun digit(c: Char) {
        require(c in '0'..'9')
        begin()
        holdOp = false
        startEntryIfNeeded()
        timeEntry?.let { it.digit(c - '0'); return }
        dateEntry?.let { it.digit(c - '0'); return }
        if (entry.count { it.isDigit() } >= MAX_DIGITS) return
        if (entry.toString() == "0") entry.setLength(0)
        entry.append(c)
    }

    fun point() {
        begin()
        holdOp = false
        startEntryIfNeeded()
        timeEntry?.let {
            // A decimal point after "MM:SS" switches to MM:SS.CC.
            if (it.stage == 1 && it.pre.length <= 2) it.stage = 3
            return
        }
        if (dateEntry != null) return
        if ('.' !in entry) entry.append('.')
    }

    /** The colon key: starts or advances a time interval entry. */
    fun colon() {
        begin()
        startEntryIfNeeded()
        if (dateEntry != null) return
        timeEntry?.let {
            if (it.stage == 1 && it.pre.length <= 2) it.stage = 2
            return
        }
        if ('.' in entry || entry.length > 5) return
        timeEntry = TimeEntry(entry.toString())
        entry.setLength(0)
    }

    /** The slash key: starts or advances a date entry. */
    fun slash() {
        begin()
        startEntryIfNeeded()
        if (timeEntry != null) return
        dateEntry?.let {
            if (it.stage == 1) it.stage = 2
            return
        }
        if ('.' in entry || entry.length > 2) return
        dateEntry = DateEntry(entry.toString())
        entry.setLength(0)
        entryNegative = false
    }

    // ---- Operators ----------------------------------------------------------------

    fun op(o: Op) {
        begin()
        if (holdOp) {
            holdOp = false
            return
        }
        if (entryRejected()) return
        when (phase) {
            Phase.ENTER_X -> {
                commitEntry()
                f = o
                y = x
                phase = Phase.OP_PENDING
            }
            Phase.OP_PENDING -> {
                f = o // A wrong operator is simply overwritten.
                clearedDisplay = prevClearedDisplay
            }
            Phase.ENTER_Y -> {
                // Chain calculation: evaluate what we have so far, then continue with the new operator.
                commitEntry()
                if (!calculate()) return
                f = o
                y = x
                phase = Phase.OP_PENDING
            }
            Phase.RESULT -> {
                f = o
                y = x
                phase = Phase.OP_PENDING
            }
        }
    }

    /** The "=" key. */
    fun evaluate() {
        begin()
        holdOp = false
        if (entryRejected()) return
        when (phase) {
            Phase.ENTER_X -> {
                commitEntry()
                // With a constant left over from an earlier "=", the new X is used with it.
                if (f != null && calculate()) phase = Phase.RESULT
            }
            Phase.OP_PENDING, Phase.ENTER_Y -> {
                commitEntry()
                if (calculate()) phase = Phase.RESULT
            }
            Phase.RESULT -> if (f != null) calculate() // Repeat: X F Y again.
        }
    }

    /** C once clears the last entry, C twice clears the calculator (memory is kept). */
    fun clear() {
        begin()
        when (phase) {
            Phase.ENTER_X -> if (hasEntry()) {
                clearEntry()
                x = Value(VType.DEC)
            } else {
                clearAll()
            }
            Phase.OP_PENDING -> clearAll()
            Phase.ENTER_Y -> {
                // The second operand is cleared and the display reads 0; the pending operation is kept.
                clearEntry()
                y = x
                phase = Phase.OP_PENDING
                clearedDisplay = true
            }
            Phase.RESULT -> clearAll() // The constant of an earlier "=" goes as well.
        }
    }

    // ---- Shifted functions --------------------------------------------------------

    /** Shifted minus: change sign of a decimal number or time interval. */
    fun signChange() {
        begin()
        if (hasEntry()) {
            // The entry is not terminated; digit entry continues.
            if (dateEntry == null) entryNegative = !entryNegative
            return
        }
        val inY = phase == Phase.ENTER_Y
        val cur = if (inY) y else x
        if ((cur.type == VType.DEC || cur.type == VType.INT) && cur.v != 0.0) {
            if (inY) y = cur.copy(v = -cur.v) else x = cur.copy(v = -cur.v)
        }
    }

    /** Shifted times: exchange X and Y. Both numbers must be in the calculator. */
    fun exchange() {
        begin()
        when (phase) {
            Phase.OP_PENDING -> {
                swap()
                phase = Phase.ENTER_Y
            }
            Phase.ENTER_Y -> {
                commitEntry()
                swap()
            }
            // X and Y are both loaded (after a result or a register recall): "=" then computes Y F X.
            else -> swap()
        }
    }

    /** Puts a register value into the calculator as a terminated entry (M, T, D, A recall). */
    fun load(v: Value) {
        begin()
        when (phase) {
            Phase.ENTER_X -> {
                clearEntry()
                x = v
            }
            Phase.OP_PENDING -> {
                phase = Phase.ENTER_Y
                clearEntry()
                y = v
            }
            Phase.ENTER_Y -> {
                clearEntry()
                y = v
            }
            Phase.RESULT -> {
                phase = Phase.ENTER_X
                clearEntry()
                x = v
            }
        }
    }

    /** Dynamic calculations: puts the live operand back into X. */
    fun forceX(v: Value) {
        x = v
    }

    /** Dynamic calculations: performs X F Y again without touching the phase. */
    fun recalc() {
        begin()
        calculate()
    }

    val phaseNow: Phase get() = phase
    val operator: Op? get() = f

    /** M: recall memory as if it had been keyed in. */
    fun recall() = load(memory)

    /**
     * Automatic equals followed by "store": terminates the entry, performs a pending operation and
     * returns the resulting value (the watch registers are read at this instant), or null on error.
     */
    fun storeValue(): Value? {
        begin()
        when (phase) {
            Phase.ENTER_X -> commitEntry()
            Phase.OP_PENDING, Phase.ENTER_Y -> {
                commitEntry()
                if (!calculate()) return null
                phase = Phase.RESULT
            }
            Phase.RESULT -> Unit
        }
        if (blink) return null
        return resolve(x)
    }

    /** Shifted M: acts as an automatic "=" and stores the result in memory. */
    fun storeToMemory() {
        storeValue()?.let { memory = it }
    }

    /** Shifted plus: marks a date entry as 21st century and terminates it. */
    fun century21() {
        begin()
        if (dateEntry == null) return // Ignored on decimals and already terminated dates.
        dateCenturyAdd = 100
        commitEntry()
    }

    /** Shifted colon: date -> day of the week (1 = Monday ... 7 = Sunday). */
    fun dayOfWeek() = modifyDisplayed {
        if (it.type == VType.DATE) {
            Value(VType.DEC, (it.v.toLong() % 7 + 1).toDouble())
        } else {
            blink = true
            null
        }
    }

    /** Shifted slash: date -> day of the year (1..366). */
    fun dayOfYear() = modifyDisplayed {
        if (it.type == VType.DATE) {
            Value(VType.DEC, dateOfDay(it.v.toLong()).dayOfYear.toDouble())
        } else {
            blink = true
            null
        }
    }

    /** Shifted divide: hours:minutes:seconds -> decimal hours. */
    fun hmsToDecimal() = modifyDisplayed {
        when (it.type) {
            VType.TOD -> Value(VType.DEC, wrapDay(it.v) / 3600.0)
            VType.INT -> Value(VType.DEC, it.v / 3600.0)
            else -> null
        }
    }

    /** Shifted equals: decimal hours -> hours:minutes:seconds. */
    fun decimalToHms() = modifyDisplayed {
        if (it.type != VType.DEC) {
            null
        } else {
            var s = (it.v * 3600.0 * 100.0).roundToLong() / 100.0
            // At 100 hours or more the format is HHHHH:MM; the original rounds up from 40 seconds (195.6583 h -> 195:39).
            if (abs(s) >= 100.0 * 3600.0) s = kotlin.math.sign(s) * floor(abs(s) / 60.0 + 1.0 / 3.0) * 60.0
            if (abs(s) > MAX_INTERVAL_SECONDS) {
                blink = true
                Value(VType.INT, if (s < 0) -MAX_INTERVAL_SECONDS else MAX_INTERVAL_SECONDS)
            } else {
                Value(VType.INT, s)
            }
        }
    }

    /** "a" (shifted p) and "p": a time interval becomes a time of day. */
    fun amPm(pm: Boolean) = modifyDisplayed {
        if (it.type != VType.INT && it.type != VType.TOD) {
            null
        } else if (it.type == VType.INT && (it.v < 3600.0 || it.v >= 13 * 3600.0)) {
            // Only 1:00 to 12:59:59 can be given an AM/PM meaning.
            blink = true
            null
        } else {
            val s = wrapDay(it.v)
            val r = when {
                fmt.twentyFour -> s
                pm -> if (s >= 3600.0 && s < 12 * 3600.0) s + 12 * 3600.0 else s
                else -> if (s >= 12 * 3600.0 && s < 13 * 3600.0) s - 12 * 3600.0 else s
            }
            Value(VType.TOD, r)
        }
    }

    /**
     * % after the second operand:
     * with + and - the percentage of X is shown (and "=" adds or subtracts it),
     * with x and / the entered number is divided by 100 (so "=" gives percent of / proportion).
     */
    fun percent() {
        begin()
        val o = f
        if (o == null || phase == Phase.ENTER_X || phase == Phase.RESULT) {
            // No second operand: the displayed number is divided by 100.
            if (phase == Phase.ENTER_X) commitEntry()
            if (phase == Phase.OP_PENDING) return
            if (x.type != VType.DEC) {
                blink = true
                return
            }
            x = Value(VType.DEC, round7(x.v / 100.0))
            return
        }
        if (phase == Phase.ENTER_Y) commitEntry()
        if (y.type != VType.DEC) {
            blink = true
            return
        }
        // + and -: the amount of the percentage of x; x and ÷ (or a time in x): the percentage as a fraction.
        val yv = round7(if ((o == Op.ADD || o == Op.SUB) && x.type == VType.DEC) x.v * y.v / 100.0 else y.v / 100.0)
        y = Value(VType.DEC, yv)
        phase = Phase.ENTER_Y
        shown = yv
    }

    // ---- Display ------------------------------------------------------------------

    fun displayText(): String {
        shownRaw?.let { return it }
        shown?.let { return formatNumber(it) }
        if (clearedDisplay && phase == Phase.OP_PENDING) return "0."
        return when (phase) {
            Phase.ENTER_X -> if (hasEntry()) entryText() else formatValue(resolve(x), fmt)
            Phase.ENTER_Y -> if (hasEntry()) entryText() else formatValue(resolve(y), fmt)
            Phase.OP_PENDING, Phase.RESULT -> formatValue(resolve(x), fmt)
        }
    }

    // ---- Internals ----------------------------------------------------------------

    private fun startEntryIfNeeded() {
        when (phase) {
            Phase.ENTER_X, Phase.ENTER_Y -> Unit
            Phase.OP_PENDING -> {
                phase = Phase.ENTER_Y
                clearEntry()
            }
            Phase.RESULT -> {
                phase = Phase.ENTER_X
                clearEntry()
            }
        }
    }

    private fun clearEntry() {
        entry.setLength(0)
        entryNegative = false
        timeEntry = null
        dateEntry = null
        dateCenturyAdd = 0
    }

    private fun clearAll() {
        x = Value(VType.DEC)
        y = Value(VType.DEC)
        f = null
        phase = Phase.ENTER_X
        clearEntry()
    }

    private fun entryValue(): Double {
        val s = entry.toString()
        val v = if (s.isEmpty() || s == ".") 0.0 else s.toDouble()
        return if (entryNegative) -v else v
    }

    /** Terminates a keyed-in number and moves it into X or Y. Does nothing if nothing was keyed in. */
    private fun commitEntry() {
        if (hasEntry()) {
            val v: Value? = when {
                timeEntry != null -> {
                    val te = timeEntry!!
                    if (!te.valid()) blink = true
                    var s = te.seconds()
                    if (entryNegative) s = -s
                    Value(VType.INT, s.coerceIn(-MAX_INTERVAL_SECONDS, MAX_INTERVAL_SECONDS))
                }
                dateEntry != null -> dateFromEntry(dateEntry!!)
                else -> Value(VType.DEC, entryValue())
            }
            if (v != null) {
                when (phase) {
                    Phase.ENTER_X -> x = v
                    Phase.ENTER_Y -> y = v
                    else -> Unit
                }
            }
        }
        clearEntry()
    }

    /** Builds a date from a terminated date entry, or null (and a blink) if it is invalid. */
    private fun dateFromEntry(de: DateEntry): Value? {
        val first = de.first.toIntOrNull() ?: 0
        val third = if (de.stage == 2) de.c else 0
        val month: Int
        val day: Int
        val yy: Int
        when (fmt.dateOrder) {
            DateOrder.MDY -> { month = first; day = de.b; yy = third }
            DateOrder.DMY -> { month = de.b; day = first; yy = third }
            // Y-M-D: with only two fields typed (year and month) the day is the 1st.
            DateOrder.YMD -> { month = de.b; day = if (de.stage == 2) de.c else 1; yy = first }
        }
        val year = 1900 + yy + dateCenturyAdd
        if (month !in 1..12 || day !in 1..31 || yy !in 0..99 || year > 2099) {
            blink = true
            return null
        }
        // A day past the end of the month rolls over: 2/30/75 becomes 3/2/75.
        val date = LocalDate.of(year, month, 1).plusDays(day - 1L)
        if (date.isAfter(LAST_DATE)) {
            blink = true
            return Value(VType.DATE, MAX_DATE_DAY.toDouble())
        }
        return Value(VType.DATE, dayNumberOf(date).toDouble())
    }

    private fun swap() {
        val t = x
        x = y
        y = t
    }

    private fun resolve(v: Value): Value = if (!v.live) {
        v
    } else {
        when (v.type) {
            VType.TOD -> Value(VType.TOD, clock.timeOfDay())
            VType.DATE -> Value(VType.DATE, clock.dayNumber().toDouble())
            VType.INT -> Value(VType.INT, clock.stopwatch())
            else -> v
        }
    }

    /** Applies [fn] to the number on the display (terminating any entry). Null = key ignored. */
    private fun modifyDisplayed(fn: (Value) -> Value?) {
        begin()
        commitEntry()
        val inY = phase == Phase.ENTER_Y
        val nv = fn(resolve(if (inY) y else x)) ?: return
        if (inY) y = nv else x = nv
    }

    /** X F Y. Returns false if the operation was rejected (wrong types); nothing changes then. */
    private fun calculate(): Boolean {
        val o = f ?: return true
        val a = resolve(x)
        val b = resolve(y)
        if (o == Op.DIV && b.type != VType.TOD && b.type != VType.DATE && b.v == 0.0 &&
            (a.type == VType.DEC || a.type == VType.INT)
        ) {
            // Division by zero: the display shows zero, flashing. The dividend and the division stay.
            blink = true
            if (b.type == VType.INT) shownRaw = "00:00.00" else shown = 0.0
            holdOp = true
            phase = Phase.OP_PENDING
            return false
        }
        var r = arith(a, o, b)
        if (r == null) {
            blink = true
            return false
        }
        when (r.type) {
            VType.DEC -> when {
                !r.v.isFinite() || abs(r.v) >= OVERFLOW_LIMIT -> {
                    blink = true
                    r = Value(VType.DEC, if (r.v < 0) -MAX_NUMBER else MAX_NUMBER)
                }
                abs(r.v) < UNDERFLOW_LIMIT -> r = Value(VType.DEC, 0.0)
                else -> r = Value(VType.DEC, round7(r.v)) // Every result is kept to 7 digits.
            }
            VType.INT -> {
                val s = (r.v * 100.0).roundToLong() / 100.0
                r = if (abs(s) > MAX_INTERVAL_SECONDS) {
                    blink = true
                    Value(VType.INT, if (s < 0) -MAX_INTERVAL_SECONDS else MAX_INTERVAL_SECONDS)
                } else {
                    Value(VType.INT, s)
                }
            }
            VType.DATE -> {
                if (r.v < 0.0 || r.v > MAX_DATE_DAY) {
                    blink = true
                    r = Value(VType.DATE, if (r.v < 0.0) 0.0 else MAX_DATE_DAY.toDouble())
                }
            }
            VType.TOD -> r = Value(VType.TOD, (r.v * 100.0).roundToLong() / 100.0)
        }
        x = r
        return true
    }

    /**
 * The operand/operator matrix of the handbook (Appendix B, "Arithmetic operation results").
 * Decimal numbers act as hours in time and as days in date arithmetic. Multiplying or dividing with
 * a time interval treats the interval as decimal hours and gives a plain decimal number
 * (stopwatch x hourly rate = cost).
 */
    private fun arith(a: Value, o: Op, b: Value): Value? {
        val ta = a.type
        val tb = b.type
        fun dec(v: Double) = Value(VType.DEC, v)
        fun itv(v: Double) = Value(VType.INT, v)
        fun tod(v: Double) = Value(VType.TOD, v)
        fun date(v: Double) = Value(VType.DATE, floor(v))
        return when (o) {
            Op.ADD -> when {
                ta == VType.DEC && tb == VType.DEC -> dec(a.v + b.v)
                ta == VType.INT && tb == VType.INT -> itv(a.v + b.v)
                ta == VType.INT && tb == VType.DEC -> itv(a.v + b.v * 3600.0)
                ta == VType.DEC && tb == VType.INT -> itv(a.v * 3600.0 + b.v)
                ta == VType.TOD && tb == VType.INT -> tod(a.v + b.v)
                ta == VType.INT && tb == VType.TOD -> tod(a.v + b.v)
                ta == VType.TOD && tb == VType.DEC -> tod(a.v + b.v * 3600.0)
                ta == VType.DEC && tb == VType.TOD -> tod(a.v * 3600.0 + b.v)
                ta == VType.DATE && tb == VType.DEC -> date(a.v + b.v)
                ta == VType.DEC && tb == VType.DATE -> date(a.v + b.v)
                else -> null
            }
            Op.SUB -> when {
                ta == VType.DEC && tb == VType.DEC -> dec(a.v - b.v)
                ta == VType.INT && tb == VType.INT -> itv(a.v - b.v)
                ta == VType.INT && tb == VType.DEC -> itv(a.v - b.v * 3600.0)
                ta == VType.DEC && tb == VType.INT -> itv(a.v * 3600.0 - b.v)
                ta == VType.DEC && tb == VType.TOD -> itv(a.v * 3600.0 - b.v)
                ta == VType.INT && tb == VType.TOD -> itv(a.v - b.v)
                ta == VType.TOD && tb == VType.INT -> tod(a.v - b.v)
                ta == VType.TOD && tb == VType.DEC -> tod(a.v - b.v * 3600.0)
                ta == VType.TOD && tb == VType.TOD -> itv(a.v - b.v)
                ta == VType.DATE && tb == VType.DEC -> date(a.v - b.v)
                ta == VType.DATE && tb == VType.DATE -> dec(a.v - b.v)
                else -> null
            }
            Op.MUL -> when {
                ta == VType.DEC && tb == VType.DEC -> dec(a.v * b.v)
                ta == VType.INT && tb == VType.DEC -> dec(hours7(a.v) * b.v)
                ta == VType.DEC && tb == VType.INT -> dec(a.v * hours7(b.v))
                ta == VType.INT && tb == VType.INT -> dec(hours7(a.v) * hours7(b.v))
                else -> null
            }
            Op.DIV -> when {
                ta == VType.DEC && tb == VType.DEC -> dec(a.v / b.v)
                ta == VType.INT && tb == VType.DEC -> dec(round7(a.v / 3600.0) / b.v)
                ta == VType.DEC && tb == VType.INT -> dec(a.v / round7(b.v / 3600.0))
                ta == VType.INT && tb == VType.INT -> dec(round7(a.v / 3600.0) / round7(b.v / 3600.0))
                else -> null
            }
        }
    }

    private fun compute(a: Double, o: Op, b: Double): Double = when (o) {
        Op.ADD -> a + b
        Op.SUB -> a - b
        Op.MUL -> a * b
        Op.DIV -> if (b == 0.0) Double.NaN else a / b
    }

    private fun entryText(): String {
        val sign = if (entryNegative) "-" else ""
        timeEntry?.let { return sign + it.text() }
        dateEntry?.let { return it.text() }
        val digits = entry.toString()
        // Integers are shown with a trailing decimal point while they are keyed in.
        if ('.' !in digits) return "$sign$digits."
        // A leading zero before the point is not shown ("0.06" reads ".06").
        return sign + digits.trimStart('0')
    }

    companion object {
        const val MAX_DIGITS = 7

        /**
         * Interval (seconds) to decimal hours the way the original does it: seconds to minutes, minutes to hours,
         * each step kept to 7 significant digits (matches the manual's examples and the microcode).
         */
        fun hours7(seconds: Double): Double {
            if (seconds == 0.0) return 0.0
            val neg = seconds < 0
            val t = abs(seconds)
            val h = floor(t / 3600.0)
            val m = floor((t - h * 3600.0) / 60.0)
            val s = t - h * 3600.0 - m * 60.0
            val minutes = m + round7(s / 60.0)
            val r = round7(h + round7(minutes / 60.0))
            return if (neg) -r else r
        }

        /** Rounds to the 7 significant digits the calculator keeps after every operation. */
        fun round7(v: Double): Double =
            if (v == 0.0 || !v.isFinite()) v else BigDecimal.valueOf(v).round(MathContext(7, RoundingMode.HALF_UP)).toDouble()
        private const val OVERFLOW_LIMIT = 1e100
        private const val MAX_NUMBER = 9.999e99
        private const val UNDERFLOW_LIMIT = 1e-99
    }
}

/** Seconds wrapped into one day (0 until 86400). */
fun wrapDay(seconds: Double): Double = ((seconds % 86400.0) + 86400.0) % 86400.0

/** Formats any value the way the display shows it (at most 9 characters). */
fun formatValue(v: Value, fmt: DisplayFormat): String = when (v.type) {
    VType.DEC -> formatNumber(v.v)
    VType.INT -> formatInterval(v.v)
    VType.TOD -> formatTimeOfDay(v.v, fmt)
    VType.DATE -> formatDate(v.v, fmt)
}

/**
 * Time of day uses cells 0..7 ("HH:MM SS", the second colon is blanked) and cell 8 as an
 * indicator: '.' = PM (12-hour mode only), '-' = alarm armed (alarm display only), blank = AM.
 */
fun formatTimeOfDay(seconds: Double, fmt: DisplayFormat, armed: Boolean = false): String {
    val s = floor(wrapDay(seconds)).toInt()
    val h = s / 3600
    val shown = if (fmt.twentyFour) h else if (h % 12 == 0) 12 else h % 12
    val hh = if (fmt.twentyFour) "%02d".format(shown) else "%2d".format(shown)
    val last = when {
        armed -> "-"
        !fmt.twentyFour && h >= 12 -> "."
        else -> " "
    }
    return "%s:%02d %02d%s".format(hh, s / 60 % 60, s % 60, last)
}

/** Date as M-DD-YY, D-MM-YY or YY-MM-DD (leading zero of the first field blanked, except for the year); a trailing '.' marks the 21st century. */
fun formatDate(day: Double, fmt: DisplayFormat): String {
    val d = dateOfDay(day.toLong())
    val century = if (d.year >= 2000) "." else " "
    val yy = d.year % 100
    return when (fmt.dateOrder) {
        DateOrder.MDY -> "%2d-%02d-%02d%s".format(d.monthValue, d.dayOfMonth, yy, century)
        DateOrder.DMY -> "%2d-%02d-%02d%s".format(d.dayOfMonth, d.monthValue, yy, century)
        DateOrder.YMD -> "%02d-%02d-%02d%s".format(yy, d.monthValue, d.dayOfMonth, century)
    }
}

/**
 * Time interval: MM:SS.CC below one hour, HH:MM:SS up to 99 h, HHHHH:MM above. A leading minus
 * marks a negative interval.
 */
fun formatInterval(seconds: Double): String {
    val neg = seconds < 0
    val hund = (abs(seconds).coerceAtMost(MAX_INTERVAL_SECONDS) * 100.0).roundToLong()
    val h = hund / 360000
    val m = hund / 6000 % 60
    val s = hund / 100 % 60
    val c = hund % 100
    val body = when {
        h == 0L -> "%02d:%02d.%02d".format(m, s, c)
        h < 100L -> "%02d:%02d:%02d".format(h, m, s)
        else -> {
            val minutes = (hund + 2000) / 6000 // HHHHH:MM: the original rounds up from 40 seconds
            "%d:%02d".format(minutes / 60, minutes % 60)
        }
    }
    // The sign sits in the leftmost cell, so a negative interval of 100 hours or more is padded after it.
    return if (neg && hund != 0L) "-" + body.padStart(8) else body
}

/**
 * Formats a number the way the HP-01 shows it: at most seven digits, trailing zeros blanked,
 * a decimal point always present (so integers end with "."), no zero before the point for
 * numbers below one. Values of 10^7 and above or below 10^-4 use scientific notation:
 * a four-digit mantissa and a two-digit exponent, e.g. "6.25 -06".
 */
fun formatNumber(v: Double): String {
    if (!v.isFinite() || abs(v) >= 1e100) return OVERFLOW_TEXT
    if (v == 0.0 || abs(v) < 1e-99) return "0."
    val neg = v < 0
    val a = abs(v)
    val sign = if (neg) "-" else ""
    if (a >= 1e7 || a < 1e-4) return sign + scientific(a)

    val intDigits = if (a >= 1.0) BigDecimal.valueOf(a).setScale(0, RoundingMode.DOWN).toPlainString().length else 0
    val rounded = BigDecimal.valueOf(a).setScale(MAX_DISPLAY_DIGITS - intDigits, RoundingMode.HALF_UP)
    if (rounded >= BigDecimal("1E7")) return sign + scientific(a)

    var s = rounded.toPlainString()
    if ('.' in s) s = s.trimEnd('0') else s += "."
    if (s.startsWith("0.") && s.length > 2) s = s.substring(1)
    return sign + s
}

private const val MAX_DISPLAY_DIGITS = 7

private fun scientific(a: Double): String {
    val bd = BigDecimal.valueOf(a).round(MathContext(4, RoundingMode.HALF_UP))
    val exp = bd.precision() - bd.scale() - 1
    val digits = bd.unscaledValue().toString().trimEnd('0').ifEmpty { "0" }
    val mantissa = digits.substring(0, 1) + "." + digits.substring(1)
    val padding = " ".repeat(4 - digits.length)
    val expSign = if (exp < 0) "-" else " "
    return mantissa + padding + expSign + abs(exp).toString().padStart(2, '0')
}
