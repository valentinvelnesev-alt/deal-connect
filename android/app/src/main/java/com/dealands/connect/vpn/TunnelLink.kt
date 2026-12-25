package com.dealands.connect.vpn

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException

/** Экранная сторона связи с VPN-сервисом. Привязывается, пока приложение видно, и сама сервис не запускает. */
class TunnelLink(private val context: Context) {
    var onPhase: (TunnelPhase, String?) -> Unit = { _, _ -> }
    var onSpeed: (Speed) -> Unit = {}

    private val main = Handler(Looper.getMainLooper())
    private var service: Messenger? = null
    private var bound = false

    private val inbox = Messenger(Handler(Looper.getMainLooper()) { message ->
        val data = message.data
        when (message.what) {
            Wire.STATE -> onPhase(TunnelPhase.from(data), data.getString("problem"))
            Wire.SPEED -> onSpeed(Speed(data.getLong("down"), data.getLong("up")))
        }
        true
    })

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            main.removeCallbacks(nobody)
            service = Messenger(binder)
            send(Wire.HELLO)
        }

        // Сервис закрылся или упал. Старая привязка к нему больше не оживёт, поэтому делаем новую.
        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            rebind()
            main.postDelayed(nobody, SILENCE)
        }
    }

    private val nobody = Runnable { onPhase(TunnelPhase.Off, null) }

    /** Приложение показали: узнаём, что сейчас с VPN. Если сервис молчит, он не запущен. */
    fun attach() {
        if (!bound) bind()
        main.postDelayed(nobody, SILENCE)
    }

    fun detach() {
        main.removeCallbacks(nobody)
        send(Wire.BYE)
        unbind()
    }

    /** План подключения к этому моменту уже сохранён в файл. */
    fun start() {
        main.removeCallbacks(nobody)
        val intent = Intent(context, DealVpnService::class.java).setAction(DealVpnService.ACTION_START)
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        if (service == null) rebind()
    }

    /** Разрешение на уведомления получено: пусть сервис покажет своё ещё раз. */
    fun showNotification() = send(Wire.NOTIFY)

    fun stop() {
        runCatching { context.startService(Intent(context, DealVpnService::class.java).setAction(DealVpnService.ACTION_STOP)) }
        // Сервиса уже нет: ответить некому, поэтому через миг сами считаем VPN выключенным.
        if (service == null) main.postDelayed(nobody, SILENCE)
    }

    private companion object {
        /** Сколько ждать ответа от сервиса, миллисекунды. */
        const val SILENCE = 700L
    }

    private fun rebind() {
        if (bound) { unbind(); bind() }
    }

    private fun bind() {
        // Без BIND_AUTO_CREATE: привязка ждёт сервис, а не поднимает его.
        bound = context.bindService(Intent(context, DealVpnService::class.java).setAction(DealVpnService.ACTION_BIND), connection, 0)
    }

    private fun unbind() {
        if (bound) runCatching { context.unbindService(connection) }
        bound = false
        service = null
    }

    private fun send(what: Int) {
        try {
            service?.send(Message.obtain(null, what).apply { replyTo = inbox })
        } catch (_: RemoteException) {
            service = null
        }
    }
}
