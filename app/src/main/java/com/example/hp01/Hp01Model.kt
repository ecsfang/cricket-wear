package com.example.hp01

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.Duration
import java.time.LocalDateTime
import kotlin.math.floor

/** Number of LED cells: 9 (patent US4158285): a sign cell, 7 digits and a decimal point. */
const val DISPLAY_DIGITS = 9

/**
 * FLUSH: ordinary round key with a white label.
 * FINGER: key that can be pressed with a fingertip (D, A, M, T); gold label and a ring.
 * COLLAR: recessed finger key (R, S) sitting in a metal collar.
 * SHIFT: the shift key, drawn as a gold triangle instead of text.
 */
enum class KeyKind { FLUSH, FINGER, COLLAR, SHIFT }

data class KeyDef(
    val id: String,
    val label: String = id,
    val kind: KeyKind = KeyKind.FLUSH,
)

/**
 * 4 rows x 7 columns, read from a photo of the real watch and the owner's guide.
 * "p" is the PM prefix. The legends under row 2 are reached with the shift key first:
 * DW day of week, 21 twenty-first century, -/+ change sign, exchange X and Y,
 * T> hours:minutes:seconds to decimal hours, >T the reverse, and the last one (AM prefix).
 */
object KeyLayout {
    val rows: List<List<KeyDef>> = listOf(
        listOf(
            KeyDef("R", kind = KeyKind.COLLAR),
            KeyDef("0"), KeyDef("1"), KeyDef("2"), KeyDef("3"), KeyDef("4"),
            KeyDef("S", kind = KeyKind.COLLAR),
        ),
        listOf(
            KeyDef(".", "•"),
            KeyDef("5"), KeyDef("6"), KeyDef("7"), KeyDef("8"), KeyDef("9"),
            KeyDef("C"),
        ),
        listOf(
            KeyDef(":"),
            KeyDef("+"), KeyDef("-", "−"), KeyDef("x", "×"), KeyDef("div", "÷"),
            KeyDef("="),
            KeyDef("p"),
        ),
        listOf(
            KeyDef("D", kind = KeyKind.FINGER),
            KeyDef("/"),
            KeyDef("A", kind = KeyKind.FINGER),
            KeyDef("^", "", KeyKind.SHIFT),
            KeyDef("M", kind = KeyKind.FINGER),
            KeyDef("%"),
            KeyDef("T", kind = KeyKind.FINGER),
        ),
    )

    /** Small gold legends printed under row 2 (index 1). "<>" is the exchange arrows. */
    val legendsUnderRow2: List<String> = listOf("DW", "21", "−/+", "<>", "T>", ">T", "α")
}

private enum class Mode { CALC, TIME, DATE, ALARM, STOPWATCH }

/** Settings that survive an app restart. */
class PersistedSettings(
    /** Watch register = system clock + this offset (this is how the watch is "set"). */
    var offsetMs: Long = 0L,
    var twentyFour: Boolean = false,
    var dateOrder: DateOrder = DateOrder.MDY,
    var alarmSeconds: Int = 0,
    var alarmArmed: Boolean = false,
    /** Stopwatch/timer: value at [swRefMs] (seconds), wall-clock reference, running, counting down. */
    var swBase: Double = 0.0,
    var swRefMs: Long = 0L,
    var swRunning: Boolean = false,
    var swDown: Boolean = false,
    /** Memory register (VType ordinal and value). */
    var memType: Int = 0,
    var memV: Double = 0.0,
)

/**
 * Key handling and display text.
 *
 * The calculator is [CalcEngine]. T, D and A recall the watch, date and alarm registers; shifted
 * T, D and A store the displayed value there. The watch register is the system clock plus an offset
 * (setting the time changes only the offset). The stopwatch/timer comes in step 3.
 * The display lights up on every key press and goes dark again after a timeout,
 * like the original LED display.
 */
class Hp01State(
    private val sysNow: () -> LocalDateTime = { LocalDateTime.now() },
    private val settings: PersistedSettings = PersistedSettings(),
    private val onSettingsChanged: (PersistedSettings) -> Unit = {},
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val fmt = DisplayFormat(settings.twentyFour, settings.dateOrder)

    private val clock = object : WatchClock {
        override fun timeOfDay() = watchNow().toLocalTime().toNanoOfDay() / 1e9
        override fun dayNumber() = dayNumberOf(watchNow().toLocalDate())
        override fun stopwatch() = swNow()
    }

    private val calc = CalcEngine(clock, fmt).also {
        it.memory = Value(VType.values()[settings.memType.coerceIn(0, 3)], settings.memV)
    }
    private var savedMemory = calc.memory

    init {
        // A timer that ran out while the app was closed has become a stopwatch.
        val el = (nowMs() - settings.swRefMs) / 1000.0
        if (settings.swRunning && settings.swDown && settings.swBase - el <= 0.0) {
            settings.swBase = el - settings.swBase
            settings.swRefMs = nowMs()
            settings.swDown = false
        }
    }

    var lit by mutableStateOf(true)
        private set

    /** Incremented on every key press; restarts the display timeout and triggers recomposition. */
    var wakeCount by mutableIntStateOf(0)
        private set

    /** Incremented when the alarm fires; the UI starts the buzzer on a change. */
    var ringCount by mutableIntStateOf(0)
        private set

    /** True while the alarm buzzer sounds; any key press stops it. */
    var ringing by mutableStateOf(false)
        private set

    private var mode by mutableStateOf(Mode.TIME)
    private var shift = false
    private var lastTick = -1.0

    /** Frozen display of a split (R while the stopwatch runs); S returns to the running display. */
    private var splitFrozen: Double? = null

    /** Dynamic calculation: re-evaluated once per second while the stopwatch runs. */
    private var dynamic: (() -> Unit)? = null
    private var lastDynSec = -1L

    /** True after a conversion of the live stopwatch, so that "x 60 =" can stay dynamic. */
    private var liveDerived = false

    /** Restarts the display timeout without blinking (dynamic updates). */
    var keepAlive by mutableIntStateOf(0)
        private set

    /** The stopwatch register in seconds, quantised to hundredths. */
    private fun swNow(): Double {
        if (!settings.swRunning) return settings.swBase
        val el = (nowMs() - settings.swRefMs) / 1000.0
        val v = if (settings.swDown) {
            val r = settings.swBase - el
            if (r > 0.0) r else -r // Past zero it already counts up (see tick()).
        } else {
            wrapDay(settings.swBase + el)
        }
        return floor(v * 100.0 + 1e-6) / 100.0
    }

    /** The watch register as a date and time. */
    private fun watchNow(): LocalDateTime = sysNow().plus(Duration.ofMillis(settings.offsetMs))

    /** True while the display should flash (overflow, division by zero or a rejected key). */
    val flashing: Boolean
        get() {
            wakeCount // Read to subscribe to key presses.
            return mode == Mode.CALC && calc.flash
        }

    /** How long the display stays lit after the last key press, as on the real watch. */
    val displayTimeoutMs: Long
        get() = when (mode) {
            // The original shows the time for 2.5 s and everything else for 6.5 s (to save power); here both are doubled.
            // The watch has no such need, so the times are doubled: the behaviour stays similar.
            Mode.TIME -> 2 * 2500L
            Mode.STOPWATCH -> 600_000L // The stopwatch display stays on (10 minutes as a safety limit).
            else -> 2 * 6500L
        }

    fun sleep() {
        lit = false
    }

    /** Re-reads the saved settings (the alarm receiver may have changed them while the app was paused). */
    fun reload(s: PersistedSettings) {
        settings.offsetMs = s.offsetMs
        settings.alarmSeconds = s.alarmSeconds
        settings.alarmArmed = s.alarmArmed
        settings.swBase = s.swBase
        settings.swRefMs = s.swRefMs
        settings.swRunning = s.swRunning
        settings.swDown = s.swDown
        lastTick = -1.0
        dynamic = null
        wakeCount++
    }

    /** Call a few times per second. Returns true when the alarm has just fired. */
    fun tick(): Boolean {
        val tod = floor(clock.timeOfDay())
        val last = lastTick
        lastTick = tod
        var fired = false
        // Timer: when the countdown reaches zero the buzzer sounds and the stopwatch counts up.
        if (settings.swRunning && settings.swDown) {
            val el = (nowMs() - settings.swRefMs) / 1000.0
            if (settings.swBase - el <= 0.0) {
                settings.swBase = el - settings.swBase
                settings.swRefMs = nowMs()
                settings.swDown = false
                persist()
                ringing = true
                ringCount++
                lit = true
                keepAlive++
                fired = true
            }
        }
        // Dynamic calculations are repeated once per second.
        val sec = nowMs() / 1000
        dynamic?.let { dyn ->
            if (sec != lastDynSec && settings.swRunning) {
                lastDynSec = sec
                dyn()
                if (calc.flash) dynamic = null
                lit = true
                keepAlive++
            }
        }
        if (!settings.alarmArmed || last < 0.0) return fired
        val a = settings.alarmSeconds.toDouble()
        val crossed = if (tod >= last) a > last && a <= tod else a > last || a <= tod
        if (!crossed) return fired
        // The alarm disarms itself when it rings.
        settings.alarmArmed = false
        onSettingsChanged(settings)
        ringing = true
        ringCount++
        mode = Mode.TIME
        lit = true
        wakeCount++
        return true
    }

    fun press(key: KeyDef) {
        lit = true
        wakeCount++
        ringing = false
        dynamic = null // Any key ends a dynamic calculation.
        val id = key.id
        if (!shift && id.length == 1 && id[0].isDigit() && calc.phaseNow == CalcEngine.Phase.ENTER_X) {
            liveDerived = false
        }
        if (shift) {
            shift = false
            pressShifted(id)
            afterKey()
            return
        }
        pressPlain(id)
        afterKey()
    }

    /** Saves the memory register when it has changed. */
    private fun afterKey() {
        if (calc.memory != savedMemory) {
            savedMemory = calc.memory
            settings.memType = calc.memory.type.ordinal
            settings.memV = calc.memory.v
            persist()
        }
    }

    private fun pressPlain(id: String) {
        when {
            id.length == 1 && id[0].isDigit() -> calcKey { calc.digit(id[0]) }
            id == "." -> calcKey { calc.point() }
            id == ":" -> calcKey { calc.colon() }
            id == "/" -> calcKey { calc.slash() }
            id == "+" -> calcKey { calc.op(Op.ADD) }
            id == "-" -> calcKey { calc.op(Op.SUB) }
            id == "x" -> calcKey { calc.op(Op.MUL) }
            id == "div" -> calcKey { calc.op(Op.DIV) }
            id == "=" -> equalsKey()
            id == "C" -> calcKey { calc.clear() }
            id == "M" -> calcKey { calc.recall() }
            id == "%" -> calcKey { calc.percent() }
            id == "p" -> calcKey { calc.amPm(true) }
            id == "R" -> readKey()
            id == "^" -> shift = true
            id == "T" -> showRegister(Mode.TIME, Value(VType.TOD, live = true))
            id == "D" -> showRegister(Mode.DATE, Value(VType.DATE, live = true))
            id == "A" -> showRegister(Mode.ALARM, Value(VType.TOD, settings.alarmSeconds.toDouble()))
            id == "S" -> stopwatchKey()
            else -> Unit
        }
    }

    /** R: display read; with the stopwatch displayed it resets (stopped) or takes a split (running). */
    private fun readKey() {
        if (mode == Mode.STOPWATCH) {
            if (settings.swRunning) {
                val split = swNow()
                splitFrozen = split
                calc.load(Value(VType.INT, split)) // The split is a register recall: usable as an operand.
            } else {
                settings.swBase = 0.0
                settings.swDown = false
                splitFrozen = null
                persist()
            }
        } else {
            calcKey { }
        }
    }

    /** S: show the stopwatch; when it is already displayed, start or stop it. */
    private fun stopwatchKey() {
        if (mode == Mode.STOPWATCH && splitFrozen == null) {
            if (settings.swRunning) {
                settings.swBase = swNow()
                settings.swRunning = false
            } else {
                settings.swRefMs = nowMs()
                settings.swRunning = true
            }
            persist()
        } else {
            splitFrozen = null
            showRegister(Mode.STOPWATCH, Value(VType.INT, live = true))
        }
    }

    /** "=": with the running stopwatch as first operand the result is kept up to date every second. */
    private fun equalsKey() {
        val pre = calc.x
        val derived = liveDerived
        calcKey { calc.evaluate() }
        if (calc.flash || calc.phaseNow != CalcEngine.Phase.RESULT || !settings.swRunning) return
        if (pre.live && pre.type == VType.INT) {
            dynamic = {
                calc.forceX(Value(VType.INT, live = true))
                calc.recalc()
            }
        } else if (derived) {
            // Decimal hours (from S, shifted divide) times a rate, e.g. cost per hour.
            dynamic = {
                calc.forceX(Value(VType.INT, live = true))
                calc.hmsToDecimal()
                calc.recalc()
            }
        }
        lastDynSec = -1L
    }

    private fun pressShifted(id: String) {
        when (id) {
            // The gold legends are printed above the key they belong to (manual p. 10).
            ":" -> calcKey { calc.dayOfWeek() }
            "/" -> calcKey { calc.dayOfYear() }
            "+" -> calcKey { calc.century21() }
            "-" -> calcKey { calc.signChange() }
            "x" -> calcKey { calc.exchange() }
            "div" -> {
                val live = calc.x.live && calc.x.type == VType.INT && settings.swRunning
                calcKey { calc.hmsToDecimal() }
                if (live && !calc.flash) {
                    liveDerived = true
                    dynamic = {
                        calc.forceX(Value(VType.INT, live = true))
                        calc.hmsToDecimal()
                    }
                    lastDynSec = -1L
                }
            }
            "=" -> calcKey { calc.decimalToHms() }
            "p" -> calcKey { calc.amPm(false) }
            "M" -> calcKey { calc.storeToMemory() }
            "T" -> storeTime()
            "D" -> storeDate()
            "A" -> storeAlarm()
            "S" -> storeStopwatch()
            "." -> { // Mode toggles only act while the matching data is displayed.
                when (mode) {
                    Mode.TIME, Mode.ALARM -> fmt.twentyFour = !fmt.twentyFour
                    Mode.DATE -> fmt.dateOrder = fmt.dateOrder.next()
                    else -> Unit
                }
                persist()
            }
            // Keys without a shifted function act as they do unshifted (the shift key is a plain key).
            "^" -> Unit
            else -> pressPlain(id)
        }
    }

    private inline fun calcKey(action: () -> Unit) {
        mode = Mode.CALC
        action()
    }

    /** T, D, A: show the register and also load it into the calculator as an operand. */
    private fun showRegister(m: Mode, v: Value) {
        calc.load(v)
        mode = m
    }

    /** Rejected store: show the calculator display, blinking. */
    private fun rejectStore() {
        mode = Mode.CALC
        calc.softError()
    }

    private fun storeTime() {
        val v = calc.storeValue()
        if (v == null) {
            mode = Mode.CALC
            return
        }
        if (v.type != VType.INT && v.type != VType.TOD) {
            rejectStore()
            return
        }
        val w = watchNow()
        // A time interval is read as a 24 h time. A computed time of day may lie outside one day,
        // e.g. T + 48 h: then the date moves with it.
        val secs = if (v.type == VType.INT) wrapDay(v.v) else v.v
        val target = w.toLocalDate().atStartOfDay().plusNanos((secs * 1e9).toLong())
        settings.offsetMs = Duration.between(sysNow(), target).toMillis()
        lastTick = -1.0
        persist()
        mode = Mode.TIME
    }

    private fun storeDate() {
        val v = calc.storeValue()
        if (v == null) {
            mode = Mode.CALC
            return
        }
        if (v.type != VType.DATE) {
            rejectStore()
            return
        }
        val target = dateOfDay(v.v.toLong()).atTime(watchNow().toLocalTime())
        settings.offsetMs = Duration.between(sysNow(), target).toMillis()
        lastTick = -1.0
        persist()
        mode = Mode.DATE
    }

    /** Shifted S: loads the stopwatch. Non-zero counts down (timer), zero clears it. */
    private fun storeStopwatch() {
        val v = calc.storeValue()
        if (v == null) {
            mode = Mode.CALC
            return
        }
        val ok = (v.type == VType.INT && v.v >= 0.0 && v.v < 100.0 * 3600.0) ||
            (v.type == VType.DEC && v.v == 0.0)
        if (!ok) {
            rejectStore()
            return
        }
        settings.swBase = if (v.type == VType.INT) v.v else 0.0
        settings.swDown = settings.swBase > 0.0
        settings.swRefMs = nowMs()
        splitFrozen = null
        persist()
        mode = Mode.STOPWATCH
        calc.load(Value(VType.INT, live = true)) // The displayed timer is the X register (dynamic calculations).
    }

    private fun storeAlarm() {
        if (mode == Mode.ALARM) {
            // Alarm displayed: shifted A toggles armed / disarmed.
            settings.alarmArmed = !settings.alarmArmed
            persist()
            return
        }
        val v = calc.storeValue()
        if (v == null) {
            mode = Mode.CALC
            return
        }
        if (v.type != VType.INT && v.type != VType.TOD) {
            rejectStore()
            return
        }
        // The alarm is a plain 24 h time without a date. Storing it arms it.
        settings.alarmSeconds = floor(wrapDay(v.v)).toInt()
        settings.alarmArmed = true
        persist()
        mode = Mode.ALARM
    }

    private fun persist() {
        settings.twentyFour = fmt.twentyFour
        settings.dateOrder = fmt.dateOrder
        onSettingsChanged(settings)
    }

    fun displayText(now: LocalDateTime): String {
        wakeCount // Read to subscribe to key presses.
        val w = now.plus(Duration.ofMillis(settings.offsetMs))
        return when (mode) {
            Mode.TIME -> formatTimeOfDay(w.toLocalTime().toSecondOfDay().toDouble(), fmt)
            Mode.DATE -> formatDate(dayNumberOf(w.toLocalDate()).toDouble(), fmt)
            Mode.ALARM -> formatTimeOfDay(settings.alarmSeconds.toDouble(), fmt, settings.alarmArmed)
            Mode.STOPWATCH -> formatInterval(splitFrozen ?: swNow())
            Mode.CALC -> calc.displayText()
        }
    }
}

/** One display cell: a digit/sign/blank, or a lone '.' or ':' (the dots of that LED module). */
data class Cell(val glyph: Char)

/**
 * Turns a text such as "3.141593" into right-aligned display cells.
 * As on the real display, '.' and ':' are cells of their own: the dots belong to the LED module
 * of that cell, so "3.141593" fills 8 of the 9 cells (3 . 1 4 1 5 9 3).
 */
fun parseCells(text: String, digits: Int = DISPLAY_DIGITS): List<Cell> {
    val out = mutableListOf<Cell>()
    for (ch in text) {
        out += Cell(if (ch == '/') '.' else ch)
    }
    val tail = out.takeLast(digits)
    return List(digits - tail.size) { Cell(' ') } + tail
}
