package com.alp.compound

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

// Phase 4: daily reminders and the rest timer alarm.
// Settings live in SharedPreferences (per device, not in backups). Each reminder schedules only its
// next time; when it fires, the receiver checks whether it's still needed, maybe notifies, and
// schedules the next one. After a reboot or app update everything is scheduled again.

enum class Reminder(val key: String, val title: String, val hour: Int, val minute: Int, val id: Int) {
    WEIGH("weigh", "Morning weigh-in", 7, 30, 11),
    TRAIN("train", "Workout / cardio day", 17, 0, 12),
    HABITS("habits", "Daily checkboxes", 21, 0, 13),
    MISSED("missed", "3 planned days missed in a row", 10, 0, 14),
    // 0.6: fires every day at its time but only says something on Sundays.
    REVIEW("review", "Sunday review reminder", 20, 0, 15)
}

object Reminders {
    private const val CH_REST = "rest"
    private const val CH_REMIND = "reminders"
    private const val ACTION_REMIND = "com.alp.compound.REMIND"
    private const val ACTION_REST = "com.alp.compound.REST_DONE"
    private const val REST_ID = 1

    fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences("reminders", Context.MODE_PRIVATE)

    fun isOn(ctx: Context, r: Reminder) = prefs(ctx).getBoolean(r.key + "_on", false)
    fun hour(ctx: Context, r: Reminder) = prefs(ctx).getInt(r.key + "_h", r.hour)
    fun minute(ctx: Context, r: Reminder) = prefs(ctx).getInt(r.key + "_m", r.minute)

    fun set(ctx: Context, r: Reminder, on: Boolean, h: Int = hour(ctx, r), m: Int = minute(ctx, r)) {
        prefs(ctx).edit().putBoolean(r.key + "_on", on).putInt(r.key + "_h", h).putInt(r.key + "_m", m).apply()
        schedule(ctx, r)
    }

    fun canNotify(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_REST, "Rest timer", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Tells you when rest between sets is over"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 400, 200, 400)
        })
        nm.createNotificationChannel(NotificationChannel(CH_REMIND, "Reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Weigh-in, training day, checkboxes and missed-days reminders"
        })
    }

    fun notify(ctx: Context, id: Int, rest: Boolean, title: String, text: String) {
        if (!canNotify(ctx)) return
        channels(ctx)
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, if (rest) CH_REST else CH_REMIND)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .apply { if (rest) setCategory(Notification.CATEGORY_ALARM) }
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(id, n)
    }

    private fun pending(ctx: Context, action: String, code: Int, key: String?): PendingIntent =
        PendingIntent.getBroadcast(ctx, code,
            Intent(ctx, ReminderReceiver::class.java).setAction(action).apply { key?.let { putExtra("key", it) } },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun setAlarm(ctx: Context, atMs: Long, pi: PendingIntent) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
    }

    fun schedule(ctx: Context, r: Reminder) {
        val pi = pending(ctx, ACTION_REMIND, r.id, r.key)
        val am = ctx.getSystemService(AlarmManager::class.java)
        am.cancel(pi)
        if (!isOn(ctx, r)) return
        val now = LocalDateTime.now()
        var at = now.toLocalDate().atTime(hour(ctx, r), minute(ctx, r))
        if (!at.isAfter(now)) at = at.plusDays(1)
        setAlarm(ctx, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pi)
    }

    fun scheduleAll(ctx: Context) = Reminder.values().forEach { schedule(ctx, it) }

    // ---- Rest timer ----

    fun restEnd(ctx: Context): Long = prefs(ctx).getLong("rest_end", 0L)

    /** "Rest", "Warm-up" or "Stretching": the name on the timer bar and in the notification. */
    fun restKind(ctx: Context): String = prefs(ctx).getString("rest_kind", "Rest") ?: "Rest"

    fun startRest(ctx: Context, seconds: Int, kind: String = "Rest") {
        val end = System.currentTimeMillis() + seconds * 1000L
        prefs(ctx).edit().putLong("rest_end", end).putString("rest_kind", kind).apply()
        setAlarm(ctx, end, pending(ctx, ACTION_REST, REST_ID, null))
    }

    fun cancelRest(ctx: Context) {
        prefs(ctx).edit().putLong("rest_end", 0L).apply()
        ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx, ACTION_REST, REST_ID, null))
    }

    // ---- What each reminder says, or null if it isn't needed today ----

    fun message(ctx: Context, r: Reminder): String? {
        val data = Store(ctx).data
        val today = LocalDate.now()
        val ds = today.toString()
        return when (r) {
            Reminder.WEIGH -> if (data.weightOn(ds) != null) null
                else "Step on the scale before eating or drinking. One number a day, the average does the rest."
            Reminder.TRAIN -> {
                val di = data.dayInfo(today, today)
                when {
                    di.status == DayStatus.DONE || di.status == DayStatus.PARTIAL -> null
                    di.kind == DayKind.WORKOUT -> "Today: ${di.label}. Just show up — even a partial workout counts."
                    di.kind == DayKind.CARDIO -> "Today: cardio, 20–30 minutes. Small gains, repeated."
                    else -> null
                }
            }
            Reminder.HABITS -> {
                val left = data.habits.filter { it !in data.habitsDoneOn(ds) }
                if (data.habits.isEmpty() || left.isEmpty()) null else "Still open today: ${left.joinToString(", ")}."
            }
            Reminder.REVIEW -> if (today.dayOfWeek != java.time.DayOfWeek.SUNDAY) null
                else "Your week is ready: workouts, PBs, weight and volume. Open Compound → Today → Your week."
            Reminder.MISSED -> {
                val (n, first) = data.missedRun(today)
                val p = prefs(ctx)
                if (n < 3 || first == null || p.getString("missed_notified", "") == first.toString()) null
                else {
                    p.edit().putString("missed_notified", first.toString()).apply()
                    "$n planned days missed in a row. No guilt — just do something small today to get back on track."
                }
            }
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            "com.alp.compound.REST_DONE" -> {
                Reminders.prefs(ctx).edit().putLong("rest_end", 0L).apply()
                val kind = Reminders.restKind(ctx)
                if (kind == "Rest") Reminders.notify(ctx, 1, rest = true, title = "Rest over", text = "Time for your next set.")
                else Reminders.notify(ctx, 1, rest = true, title = "$kind done", text = "5 minutes are up. Tick it off and start your first set.")
            }
            "com.alp.compound.REMIND" -> {
                val r = Reminder.values().firstOrNull { it.key == intent.getStringExtra("key") } ?: return
                try {
                    val title = when (r) { Reminder.MISSED -> "Never miss twice"; Reminder.REVIEW -> "Your week"; else -> r.title }
                    Reminders.message(ctx, r)?.let { Reminders.notify(ctx, r.id, rest = false, title = title, text = it) }
                } finally {
                    Reminders.schedule(ctx, r)
                }
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> Reminders.scheduleAll(ctx)
        }
    }
}
