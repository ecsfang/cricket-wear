package com.example.hp01

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Process-wide flag: while the activity is in the foreground it rings the alarm itself. */
object Hp01Runtime {
    @Volatile
    var foreground = false
}

/** System time (epoch ms) of the next alarm, or null if the alarm is not armed. Pure, for testing. */
fun nextAlarmMs(s: PersistedSettings, sysNowMs: Long, zone: ZoneId): Long? {
    if (!s.alarmArmed) return null
    val sysNow = LocalDateTime.ofInstant(Instant.ofEpochMilli(sysNowMs), zone)
    val watch = sysNow.plus(Duration.ofMillis(s.offsetMs))
    var target = watch.toLocalDate().atStartOfDay().plusSeconds(s.alarmSeconds.toLong())
    if (!target.isAfter(watch)) target = target.plusDays(1)
    return sysNowMs + Duration.between(watch, target).toMillis()
}

/** Epoch ms when a running countdown reaches zero, or null. */
fun timerEndMs(s: PersistedSettings): Long? =
    if (s.swRunning && s.swDown) s.swRefMs + (s.swBase * 1000.0).toLong() else null

/** Schedules the alarm and the timer with the system so that they also ring when the app is closed. */
object AlarmScheduler {
    private const val KIND_ALARM = 1
    private const val KIND_TIMER = 2

    fun update(context: Context, s: PersistedSettings) {
        schedule(context, KIND_ALARM, nextAlarmMs(s, System.currentTimeMillis(), ZoneId.systemDefault()))
        schedule(context, KIND_TIMER, timerEndMs(s))
    }

    private fun schedule(context: Context, kind: Int, at: Long?) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val ring = Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_RING).putExtra("kind", kind)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val pi = PendingIntent.getBroadcast(context, kind, ring, flags)
        if (at == null || at <= System.currentTimeMillis()) {
            am.cancel(pi)
            return
        }
        val show = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), flags)
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi)
        } catch (e: SecurityException) {
            // Exact alarms are not permitted: fall back to an inexact alarm instead of crashing the app.
            am.set(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }
}

/** Rings the alarm or timer when the app is not in the foreground; reschedules after a reboot. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = SettingsStore(context)
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            AlarmScheduler.update(context, store.load())
            return
        }
        if (intent.action != ACTION_RING) return
        val s = store.load()
        if (intent.getIntExtra("kind", 0) == 1) {
            s.alarmArmed = false // The alarm disarms itself when it rings.
        } else if (s.swRunning && s.swDown) {
            // The timer ran out: the stopwatch now counts up from zero.
            val now = System.currentTimeMillis()
            val el = (now - s.swRefMs) / 1000.0
            if (s.swBase - el <= 0.0) {
                s.swBase = el - s.swBase
                s.swRefMs = now
                s.swDown = false
            }
        }
        store.save(s)
        if (Hp01Runtime.foreground) return // The running app rings by itself.
        val pending = goAsync()
        Thread {
            val buzzer = Buzzer(context)
            try {
                buzzer.start()
                repeat(16) {
                    buzzer.beep()
                    Thread.sleep(500)
                }
            } finally {
                buzzer.stop()
                pending.finish()
            }
        }.start()
    }

    companion object {
        const val ACTION_RING = "com.example.hp01.RING"
    }
}
