package com.dealands.connect

import android.Manifest
import android.app.UiModeManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalConfiguration
import com.dealands.connect.model.RoutingProfile
import com.dealands.connect.model.ThemeChoice
import com.dealands.connect.model.Vault
import com.dealands.connect.ui.DealTheme
import com.dealands.connect.ui.Root
import com.dealands.connect.ui.isDark

class MainActivity : ComponentActivity() {
    private val model get() = DealApp.model

    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        model.permission(it.resultCode == RESULT_OK)
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.notificationsAllowed()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Цвет системных значков верный с первого кадра, даже если тема приложения и телефона разные.
        dress(when (model.options.theme) {
            ThemeChoice.Light -> false
            ThemeChoice.Dark -> true
            ThemeChoice.System -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        })
        if (savedInstanceState == null) open(intent)
        setContent {
            val dark = isDark(model.options.theme)
            // После смены темы телефона библиотека возвращает самый первый цвет значков, поэтому ставим свой заново.
            val phone = LocalConfiguration.current
            LaunchedEffect(dark, phone) { dress(dark) }
            LaunchedEffect(model.options.theme) { tellSystem(model.options.theme) }
            LaunchedEffect(model.phase.isOn) { if (model.phase.isOn && !model.isSample) askNotifications() }
            DealTheme(dark, model.options.textSize) { Root(model) }
        }
    }

    private fun dress(dark: Boolean) {
        val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, 0x66000000)
        enableEdgeToEdge(bars, bars)
        window.decorView.setBackgroundColor(if (dark) 0xFF101217.toInt() else 0xFFEEF2FB.toInt())
    }

    override fun onStart() {
        super.onStart()
        model.askPermission = { question ->
            runCatching { vpnPermission.launch(question) }.onFailure { model.permission(false) }
        }
        model.appear()
    }

    override fun onStop() {
        model.askPermission = null
        model.disappear()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    private fun open(intent: Intent?) {
        intent?.data?.let { data ->
            val profile = RoutingProfile.import(data.toString())
            // Профиль по ссылке сначала открывается для просмотра и сохраняется только кнопкой.
            if (profile != null) model.incoming = profile else model.add(data.toString())
        }
        if (BuildConfig.SAMPLES && intent != null) {
            intent.getStringExtra("theme")?.let { model.change { copy(theme = ThemeChoice.valueOf(it)) } }
            intent.getStringExtra("lang")?.let { model.change { copy(english = it == "en") } }
            intent.getStringExtra("text")?.let { model.change { copy(textSize = com.dealands.connect.model.TextSize.valueOf(it)) } }
            intent.getStringExtra("sample")?.let { model.show(it, intent.getStringExtra("state"), intent.getStringExtra("page")) }
        }
    }

    /** Заставку при запуске рисует система, поэтому ей тоже нужно знать выбранную тему. */
    private fun tellSystem(theme: ThemeChoice) {
        if (Build.VERSION.SDK_INT < 31) return
        getSystemService(UiModeManager::class.java).setApplicationNightMode(when (theme) {
            ThemeChoice.System -> UiModeManager.MODE_NIGHT_AUTO
            ThemeChoice.Light -> UiModeManager.MODE_NIGHT_NO
            ThemeChoice.Dark -> UiModeManager.MODE_NIGHT_YES
        })
    }

    /** Один раз, после первого подключения: в уведомлении видно время и есть кнопка отключения. */
    private fun askNotifications() {
        if (Build.VERSION.SDK_INT < 33 || Vault.askedNotifications) return
        Vault.askedNotifications = true
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
