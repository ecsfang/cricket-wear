package com.example.hp01

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.VibrationEffect
import android.os.Vibrator

/** The alarm buzzer: short beeps from the speaker plus vibration. */
class Buzzer(context: Context) {
    private val vibrator: Vibrator? = context.getSystemService(Vibrator::class.java)
    private var tone: ToneGenerator? = null

    companion object {
        /** Length of the key-press vibration in milliseconds. */
        const val CLICK_MS = 20L
    }

    fun start() {
        stop()
        tone = try {
            ToneGenerator(AudioManager.STREAM_ALARM, 100)
        } catch (e: RuntimeException) {
            null // No audio available: vibration only.
        }
        vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 200, 300, 200, 300, 600), -1))
    }

    /** One beep; call repeatedly while the alarm rings. */
    fun beep() {
        tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 250)
    }

    /** A very short vibration as key feedback. */
    fun click() {
        vibrator?.vibrate(VibrationEffect.createOneShot(CLICK_MS, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    fun stop() {
        vibrator?.cancel()
        tone?.release()
        tone = null
    }
}

/** Reads and writes [PersistedSettings] in SharedPreferences. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("hp01", Context.MODE_PRIVATE)

    fun load() = PersistedSettings(
        offsetMs = prefs.getLong("offsetMs", 0L),
        twentyFour = prefs.getBoolean("twentyFour", false),
        // Older versions saved a boolean "dayFirst"; map it to the new date order when no order is saved yet.
        dateOrder = DateOrder.entries.getOrElse(
            prefs.getInt("dateOrder", if (prefs.getBoolean("dayFirst", false)) DateOrder.DMY.ordinal else 0)
        ) { DateOrder.MDY },
        alarmSeconds = prefs.getInt("alarmSeconds", 0),
        alarmArmed = prefs.getBoolean("alarmArmed", false),
        swBase = java.lang.Double.longBitsToDouble(prefs.getLong("swBase", 0L)),
        swRefMs = prefs.getLong("swRefMs", 0L),
        swRunning = prefs.getBoolean("swRunning", false),
        swDown = prefs.getBoolean("swDown", false),
        memType = prefs.getInt("memType", 0),
        memV = java.lang.Double.longBitsToDouble(prefs.getLong("memV", 0L)),
    )

    fun save(s: PersistedSettings) {
        prefs.edit()
            .putLong("offsetMs", s.offsetMs)
            .putBoolean("twentyFour", s.twentyFour)
            .putInt("dateOrder", s.dateOrder.ordinal)
            .putInt("alarmSeconds", s.alarmSeconds)
            .putBoolean("alarmArmed", s.alarmArmed)
            .putLong("swBase", java.lang.Double.doubleToRawLongBits(s.swBase))
            .putLong("swRefMs", s.swRefMs)
            .putBoolean("swRunning", s.swRunning)
            .putBoolean("swDown", s.swDown)
            .putInt("memType", s.memType)
            .putLong("memV", java.lang.Double.doubleToRawLongBits(s.memV))
            .apply()
    }
}
