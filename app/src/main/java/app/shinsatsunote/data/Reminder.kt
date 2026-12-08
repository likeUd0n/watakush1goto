package app.shinsatsunote.data

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.shinsatsunote.MainActivity
import app.shinsatsunote.R
import app.shinsatsunote.domain.key
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** 記録のお知らせの種類 */
enum class ReminderKind(val id: Int, val label: String, val target: String) {
    SLEEP(101, "睡眠", "sleep"),
    CONDITION(102, "調子", "condition"),
    ;

    companion object {
        fun fromTarget(value: String?): ReminderKind? = entries.firstOrNull { it.target == value }
    }
}

/** 通知の文言（責めない表現） */
data class ReminderMessage(val title: String, val body: String)

fun reminderMessage(kind: ReminderKind): ReminderMessage = when (kind) {
    ReminderKind.SLEEP -> ReminderMessage(
        title = "睡眠を記録できます",
        body = "押すと、寝た・起きた時刻が入った画面が開きます",
    )
    ReminderKind.CONDITION -> ReminderMessage(
        title = "調子を記録できます",
        body = "押すと、今日の調子を記録する画面が開きます",
    )
}

/** お知らせを出すかどうかの純粋な判定（オフ、または当日すでに記録済みなら出さない） */
fun shouldNotify(enabled: Boolean, recordedToday: Boolean): Boolean = enabled && !recordedToday

/**
 * 次に鳴らす時刻(エポックミリ秒)を返す。
 * forceNextDay が true なら常に翌日同時刻。false なら今日の該当時刻が未来なら今日、過ぎていれば翌日。
 */
fun nextTriggerMillis(now: ZonedDateTime, timeMin: Int, forceNextDay: Boolean = false): Long {
    val safeMin = timeMin.coerceIn(0, 23 * 60 + 59)
    val time = LocalTime.of(safeMin / 60, safeMin % 60)
    var target = now.toLocalDate().atTime(time).atZone(now.zone)
    if (forceNextDay || !target.isAfter(now)) {
        target = target.plusDays(1)
    }
    return target.toInstant().toEpochMilli()
}

/** 通知の許可があるか（Android 13 以降は POST_NOTIFICATIONS と端末の通知設定の両方を見る） */
fun hasNotificationPermission(context: Context): Boolean {
    val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
    return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
}

object ReminderScheduler {
    const val CHANNEL_ID = "record_reminder"
    const val ACTION_REMIND = "app.shinsatsunote.ACTION_RECORD_REMIND"
    const val EXTRA_REMIND_TARGET = "remind_target"

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "記録のお知らせ",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "睡眠・調子をまだ記録していない日に1回だけ知らせます"
        }
        nm.createNotificationChannel(channel)
    }

    fun schedule(context: Context, kind: ReminderKind, timeMin: Int, forceNextDay: Boolean = false) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val triggerAt = nextTriggerMillis(ZonedDateTime.now(), timeMin, forceNextDay = forceNextDay)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, alarmIntent(context, kind))
    }

    fun cancel(context: Context, kind: ReminderKind) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(alarmIntent(context, kind))
    }

    fun syncAll(context: Context, settings: AppSettings) {
        ReminderKind.entries.forEach { kind ->
            if (settings.remindOn(kind)) schedule(context, kind, settings.remindMin(kind))
            else cancel(context, kind)
        }
    }

    private fun alarmIntent(context: Context, kind: ReminderKind): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_REMIND
            putExtra(EXTRA_REMIND_TARGET, kind.target)
        }
        return PendingIntent.getBroadcast(
            context,
            kind.id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val action = intent.action ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = SettingsRepository(appContext).settings.first()
                when (action) {
                    ReminderScheduler.ACTION_REMIND -> {
                        val kind = ReminderKind.fromTarget(intent.getStringExtra(ReminderScheduler.EXTRA_REMIND_TARGET))
                            ?: return@launch
                        val enabled = settings.remindOn(kind)
                        if (!enabled) return@launch
                        val today = LocalDate.now().key()
                        val db = AppDatabase.get(appContext)
                        val recordedToday = when (kind) {
                            ReminderKind.SLEEP -> db.sleepDao().get(today) != null
                            ReminderKind.CONDITION -> db.conditionDao().countOn(today) > 0
                        }
                        if (shouldNotify(enabled = true, recordedToday = recordedToday)) {
                            postNotification(appContext, kind)
                        }
                        ReminderScheduler.schedule(
                            appContext,
                            kind,
                            settings.remindMin(kind),
                            forceNextDay = true,
                        )
                    }
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_TIME_CHANGED,
                    Intent.ACTION_TIMEZONE_CHANGED,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    -> {
                        ReminderScheduler.syncAll(appContext, settings)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    private fun postNotification(context: Context, kind: ReminderKind) {
        if (!hasNotificationPermission(context)) return
        ReminderScheduler.ensureChannel(context)
        val msg = reminderMessage(kind)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(ReminderScheduler.EXTRA_REMIND_TARGET, kind.target)
        }
        val contentPending = PendingIntent.getActivity(
            context,
            kind.id,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(msg.title)
            .setContentText(msg.body)
            .setContentIntent(contentPending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(kind.id, notification)
        } catch (_: SecurityException) {
            // 権限が直前で取り消された場合は何もしない
        }
    }
}
