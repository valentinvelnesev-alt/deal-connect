package com.dealands.connect

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dealands.connect.model.Reminder
import com.dealands.connect.model.Subscription
import com.dealands.connect.model.Update
import com.dealands.connect.model.Vault
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Напоминание и установка обновления на настоящей системе. VPN не запускается. */
@RunWith(AndroidJUnit4::class)
class PhoneTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val context = tools.targetContext

    private fun waitFor(what: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + 15_000
        while (SystemClock.uptimeMillis() < end) { if (what()) return true; SystemClock.sleep(200) }
        return false
    }

    @Test fun reminderIsShown() {
        if (Build.VERSION.SDK_INT >= 33) tools.uiAutomation.grantRuntimePermission(context.packageName, "android.permission.POST_NOTIFICATIONS")
        val expires = System.currentTimeMillis() + 3 * Subscription.DAY.toLong() - 5_000
        Vault.saveCache(Subscription(emptyList(), null, expires, 0, 0, null, System.currentTimeMillis(), 12))
        try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            // Будильник старого срока молчит: подписку уже продлили.
            tools.runOnMainSync { Reminder().onReceive(context, Intent().putExtra("expires", expires - 1)) }
            assertTrue(manager.activeNotifications.none { it.id == 3 })
            tools.runOnMainSync { Reminder().onReceive(context, Intent().putExtra("expires", expires)) }
            assertTrue(waitFor { manager.activeNotifications.any { it.id == 3 } })
            val title = manager.activeNotifications.first { it.id == 3 }.notification.extras.getCharSequence("android.title").toString()
            assertEquals("Подписка закончится через 3 дня", title)
            manager.cancel(3)
        } finally {
            Vault.saveCache(null)
        }
    }

    /** Доходит до системного вопроса об установке; сам вопрос тест не подтверждает. */
    @Test fun updateAsksToInstall() {
        tools.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Update.install(context, File(context.applicationInfo.sourceDir))
        val seen = waitFor { tools.uiAutomation.rootInActiveWindow?.packageName?.contains("packageinstaller") == true }
        tools.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
        assertTrue("нет системного окна установки", seen)
    }
}
