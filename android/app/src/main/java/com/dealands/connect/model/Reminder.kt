package com.dealands.connect.model

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.dealands.connect.MainActivity
import com.dealands.connect.R
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Напоминание об окончании подписки: за три дня, за день и в день окончания. */
class Reminder : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val options = Vault.options
        val subscription = Vault.loadCache() ?: return
        // После перезагрузки телефона система забывает будильники.
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) return plan(context, options, subscription)
        val expires = subscription.expires ?: return
        if (!options.notifyEnd || intent.getLongExtra("expires", 0) != expires) return
        // Подписку могли продлить в боте, не открывая приложение: сначала спрашиваем панель, чтобы не пугать зря.
        val waiting: PendingResult? = goAsync()
        thread {
            try {
                val fresh = FutureTask { Vault.link?.let { SubscriptionLoader.load(it, Vault.deviceId, options.userAgent) } }
                thread(isDaemon = true) { fresh.run() }
                val now = runCatching { fresh.get(8, TimeUnit.SECONDS) }.getOrNull()?.also { runCatching { Vault.saveCache(it) } } ?: subscription
                if (now.expires == expires) remind(context, options, now)
                plan(context, options, now)
            } finally {
                waiting?.finish()
            }
        }
    }

    private fun remind(context: Context, options: Options, subscription: Subscription) {
        Lang.english = options.english
        val left = subscription.daysLeft() ?: return
        val title = if (left <= 0) tr("Подписка закончилась", "Your subscription has ended")
        else tr("Подписка закончится через $left ${Plural.days(left)}", "Your subscription ends in $left ${Plural.days(left)}")
        show(context, title, if (left <= 0) tr("Продлите её, чтобы VPN снова заработал.", "Renew it to get VPN working again.") else tr("Продлите её, чтобы VPN не отключился.", "Renew it to keep VPN working."))
    }

    companion object {
        private const val CHANNEL = "subscription"

        fun plan(context: Context, options: Options, subscription: Subscription?) {
            val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val now = System.currentTimeMillis()
            val expires = subscription?.expires
            val next = expires?.let { end -> listOf(3, 1, 0).map { end - it * Subscription.DAY.toLong() }.firstOrNull { it > now + 60_000 } }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val alarm = PendingIntent.getBroadcast(context, 0, Intent(context, Reminder::class.java).putExtra("expires", expires ?: 0L), flags)
            // Точность не важна: система сама выберет удобный момент и не разбудит телефон ради нас.
            if (options.notifyEnd && next != null) alarms.set(AlarmManager.RTC, next, alarm) else alarms.cancel(alarm)
        }

        private fun show(context: Context, title: String, text: String) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                NotificationChannel(CHANNEL, tr("Срок подписки", "Subscription term"), NotificationManager.IMPORTANCE_DEFAULT))
            val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(context)
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
            runCatching {
                manager.notify(3, builder.setSmallIcon(R.drawable.ic_status).setColor(0xFF2C5FE8.toInt()).setContentTitle(title).setContentText(text)
                    .setContentIntent(open).setAutoCancel(true).build())
            }
        }
    }
}

object Plural {
    fun servers(n: Int): String = if (Lang.english) (if (n == 1) "server" else "servers") else when {
        n % 100 in 11..14 -> "серверов"
        n % 10 == 1 -> "сервер"
        n % 10 in 2..4 -> "сервера"
        else -> "серверов"
    }

    fun days(n: Int): String = if (Lang.english) (if (n == 1) "day" else "days") else when {
        n % 100 in 11..14 -> "дней"
        n % 10 == 1 -> "день"
        n % 10 in 2..4 -> "дня"
        else -> "дней"
    }
}
