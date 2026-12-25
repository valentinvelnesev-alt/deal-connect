package com.dealands.connect.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TrafficStats
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import com.dealands.connect.BuildConfig
import com.dealands.connect.MainActivity
import com.dealands.connect.R
import com.dealands.connect.model.AppsMode
import com.dealands.connect.model.Journal
import com.dealands.connect.model.Lang
import com.dealands.connect.model.LogLevel
import com.dealands.connect.model.Options
import com.dealands.connect.model.Source
import com.dealands.connect.model.Statistics
import com.dealands.connect.model.tr
import libXray.DialerController
import libXray.LibXray
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * VPN. Живёт в отдельном процессе `:vpn`: телефон может выгрузить экран приложения, а подключение останется.
 * Всё, что касается ядра, идёт по очереди в одном потоке [worker]; состояние меняется только в главном.
 */
class DealVpnService : VpnService() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val clients = mutableSetOf<Messenger>()
    private var phase: TunnelPhase = TunnelPhase.Off
    private var problem: String? = null
    private var plan: TunnelPlan? = null
    private val options get() = plan?.options ?: Options()

    /** Номер последней команды. Начатое подключение сверяется с ним и бросает работу, если его отменили. */
    @Volatile private var order = 0
    private var tunnel: ParcelFileDescriptor? = null
    private var network: Network? = null
    private var watching = false
    /** Адрес сервера не нашёлся, потому что не было сети: повторим, когда она появится. */
    @Volatile private var needsNetwork = false

    private val connectivity by lazy { getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager }
    private val notifications by lazy { getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager }

    /** Соединения самого ядра должны идти мимо туннеля. Приложение и так из него исключено, это вторая страховка. */
    private val guard = object : DialerController {
        override fun protectFd(fd: Long): Boolean {
            protect(fd.toInt())
            return true
        }
    }

    // MARK: команды

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stop()
            return START_NOT_STICKY
        }
        // Пустая команда приходит, когда систему попросили держать VPN всегда или она перезапустила сервис.
        start(byUser = intent?.action == ACTION_START)
        return START_STICKY
    }

    private fun start(byUser: Boolean) {
        val mine = ++order
        saveStatistics()
        problem = null
        plan = TunnelPlan.load(this)
        Lang.english = options.english
        enter(TunnelPhase.Connecting)
        if (!showNotification()) return finish(tr("Телефон не разрешил запустить VPN в фоне. Откройте приложение и включите ещё раз.", "The phone blocked VPN from starting in the background. Open the app and connect again."))
        note("${tr("Подключение", "Connecting")}: ${plan?.name.orEmpty()}")
        worker.execute {
            try {
                val since = connect(mine, byUser) ?: return@execute
                main.post {
                    if (mine != order) return@post
                    enter(TunnelPhase.On(since))
                    showNotification()
                    note(tr("Подключено", "Connected"))
                    watchNetwork()
                    meter = counters()
                    main.removeCallbacks(chores)
                    main.postDelayed(chores, CHORES)
                    tick()
                }
            } catch (error: Throwable) {
                if (BuildConfig.DEBUG) Log.e(TAG, "connect", error)
                if (mine == order) note("${tr("Ошибка", "Error")}: ${error.message ?: error.javaClass.simpleName}")
                main.post { if (mine == order) finish(readable(error)) }
            }
        }
    }

    private fun stop() {
        if (phase != TunnelPhase.Off) enter(TunnelPhase.Stopping)
        finish(null)
    }

    /** Полное выключение, при ошибке — с её текстом. */
    private fun finish(text: String?) {
        val mine = ++order
        saveStatistics()
        main.removeCallbacks(chores)
        if (phase != TunnelPhase.Off) note(if (text == null) tr("Отключено", "Disconnected") else "${tr("Отключено", "Disconnected")}: $text")
        problem = text
        // На экране приложения причина и так видна. Уведомление нужно, когда оно закрыто.
        if (text != null && clients.isEmpty() && options.notifyDrop) alert(text)
        if (watching) runCatching { connectivity.unregisterNetworkCallback(watcher) }
        watching = false
        needsNetwork = false
        worker.execute {
            closeAll()
            main.post {
                // Пока туннель закрывался, могли попросить включить его снова.
                if (mine != order) return@post
                enter(TunnelPhase.Off)
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else stopForeground(true)
                stopSelf()
            }
        }
    }

    override fun onRevoke() = finish(tr("VPN выключен: его заняло другое приложение или отозвано разрешение.", "VPN is off: another app took over or the permission was revoked."))

    override fun onDestroy() {
        order++
        SessionMark.write(this, null)
        worker.execute(::closeAll)
        worker.shutdown()
        runCatching { worker.awaitTermination(2, TimeUnit.SECONDS) }
        super.onDestroy()
    }

    // MARK: подключение, поток worker

    /** Возвращает время включения или `null`, если подключение отменили. */
    private fun connect(mine: Int, byUser: Boolean): Long? {
        val plan = plan ?: throw XrayCore.Failure(tr("Откройте приложение и выберите сервер.", "Open the app and choose a server."))
        val options = plan.options
        if (prepare(this) != null) throw XrayCore.Failure(tr("Разрешите приложению включать VPN.", "Allow the app to turn on VPN."))
        XrayCore.prepare(guard)
        useDns(connectivity.activeNetwork)

        Journal.trim(this)
        val log = CoreLog(options.logLevel, Journal.Tunnel.path(this).path, if (options.logAccess) Journal.Access.path(this).path else null)
        val builder = XrayConfig(options.profile, geoData(this), log)
        val config = when (val source = plan.source) {
            is Source.Link -> builder.fromOutbound(XrayCore.outbound(source.text))
            is Source.Config -> builder.fromSubscription(source.text)
        }
        XrayCore.stop()
        // Адреса серверов узнаём заранее, пока трафик ещё идёт обычным путём.
        val found = Resolver.find(XrayConfig.serverHosts(config))
        if (mine != order) return null
        needsNetwork = found.values.any { it.isEmpty() }
        if (byUser) check(config, options.testUrl, mine)
        if (mine != order) return null
        XrayConfig.pin(found, config)

        // Прежний туннель закрываем после нового: при смене сервера трафик не успевает уйти мимо VPN.
        val fresh = open(options) ?: throw XrayCore.Failure(tr("Телефон не дал включить VPN. Попробуйте ещё раз.", "The phone did not let VPN start. Try again."))
        tunnel?.close()
        tunnel = fresh
        XrayConfig.setTunnel(fresh.fd, config)
        XrayCore.run(config)
        if (mine != order) return null
        return SystemClock.elapsedRealtime()
    }

    /** Экран говорит «подключено», только если через сервер действительно открывается интернет. */
    private fun check(config: JSONObject, testUrl: String, mine: Int) {
        if (connectivity.activeNetwork == null) throw XrayCore.Failure(tr("Нет интернета. Проверьте Wi‑Fi или мобильную сеть.", "No internet. Check Wi‑Fi or mobile data."))
        for (url in listOf(testUrl, "https://cp.cloudflare.com/generate_204", Options.TEST_URL).distinct().take(2)) {
            if (mine != order || XrayCore.answers(config, url, seconds = 6)) return
        }
        throw XrayCore.Failure(tr("Сервер не отвечает. Выберите другой или попробуйте позже.", "The server is not responding. Choose another or try later."))
    }

    private fun open(options: Options): ParcelFileDescriptor? {
        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(XrayConfig.MTU)
            .addAddress("198.18.0.1", 30)
            .addDnsServer(XrayConfig.TUN_DNS)
            .setConfigureIntent(openApp())
        val only = options.appsMode == AppsMode.Only && options.apps.count { app -> runCatching { builder.addAllowedApplication(app) }.isSuccess } > 0
        if (!only) {
            // Само приложение всегда идёт мимо туннеля, иначе соединения ядра вернулись бы в него же.
            builder.addDisallowedApplication(packageName)
            // Удалённое с телефона приложение не должно мешать подключению.
            if (options.appsMode == AppsMode.Except) for (app in options.apps) runCatching { builder.addDisallowedApplication(app) }
        }
        for ((address, prefix) in Routes.publicV4()) builder.addRoute(address, prefix)
        // IPv6 тоже забираем в туннель, иначе часть трафика ушла бы мимо VPN. На старых ядрах его может не быть.
        runCatching { builder.addAddress("fd00:dea1::1", 126).addRoute("2000::", 3) }
        if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)
        return builder.establish()
    }

    /** DNS текущей сети для самого ядра. Без этого внутри Android оно ищет несуществующий локальный DNS. */
    private fun useDns(network: Network?) {
        val own = network?.let(connectivity::getLinkProperties)?.dnsServers.orEmpty().filterIsInstance<Inet4Address>().firstOrNull()
        runCatching { LibXray.setDNS(guard, (own?.hostAddress ?: "77.88.8.8") + ":53") }
    }

    private fun closeAll() {
        XrayCore.stop()
        runCatching { tunnel?.close() }
        tunnel = null
    }

    // MARK: смена сети

    /** Приложение исключено из туннеля, поэтому сеть по умолчанию для него — настоящая: Wi‑Fi или мобильная. */
    private val watcher = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { main.post { switchTo(network) } }
        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
            main.post { if (network == this@DealVpnService.network) worker.submitSafely { useDns(network) } }
        }
    }

    private fun watchNetwork() {
        if (watching) return
        network = connectivity.activeNetwork
        watching = true
        if (Build.VERSION.SDK_INT >= 24) connectivity.registerDefaultNetworkCallback(watcher)
        else connectivity.registerNetworkCallback(
            NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(), watcher)
    }

    private fun switchTo(next: Network) {
        // До Android 7 система сообщает обо всех сетях сразу, поэтому спрашиваем, какая сейчас основная.
        val current = if (Build.VERSION.SDK_INT >= 24) next else connectivity.activeNetwork ?: next
        if (!phase.isOn || current == network) return
        network = current
        note(tr("Сеть сменилась", "Network changed"))
        if (needsNetwork) return start(byUser = false)
        worker.submitSafely {
            useDns(current)
            XrayCore.resetConnections()
        }
    }

    private fun java.util.concurrent.ExecutorService.submitSafely(work: () -> Unit) {
        if (!isShutdown) execute { runCatching(work) }
    }

    // MARK: связь с экраном

    private val inbox = Messenger(Handler(Looper.getMainLooper()) { message ->
        when (message.what) {
            Wire.HELLO -> { clients += message.replyTo; report(message.replyTo); saveStatistics(); tick() }
            // Разрешение на уведомления дали уже после подключения: показываем то, чего не было видно.
            Wire.NOTIFY -> if (phase.isActive) showNotification()
            Wire.BYE -> clients -= message.replyTo
        }
        true
    })

    override fun onBind(intent: Intent?): IBinder? = if (intent?.action == ACTION_BIND) inbox.binder else super.onBind(intent)

    private fun enter(next: TunnelPhase) {
        phase = next
        SessionMark.write(this, (next as? TunnelPhase.On)?.since)
        clients.toList().forEach(::report)
    }

    private fun report(client: Messenger) = send(client, Wire.STATE, phase.toBundle(problem))

    private fun send(client: Messenger, what: Int, data: Bundle) {
        try {
            client.send(Message.obtain(null, what).apply { this.data = data })
        } catch (_: RemoteException) {
            clients -= client
        }
    }

    private var ticking = false
    private var last = Triple(0L, 0L, 0L)

    /** Скорость считаем, только пока приложение открыто на экране. */
    private fun tick() {
        if (ticking || clients.isEmpty() || !phase.isOn) return
        ticking = true
        last = counters()
        main.postDelayed(ticker, 1000)
    }

    private val ticker: Runnable = object : Runnable {
        override fun run() {
            if (clients.isEmpty() || !phase.isOn) { ticking = false; return }
            val now = counters()
            val seconds = ((now.third - last.third) / 1000.0).coerceAtLeast(0.5)
            val data = Bundle().apply {
                putLong("down", ((now.first - last.first).coerceAtLeast(0) / seconds).toLong())
                putLong("up", ((now.second - last.second).coerceAtLeast(0) / seconds).toLong())
            }
            last = now
            clients.toList().forEach { send(it, Wire.SPEED, data) }
            main.postDelayed(this, 1000)
        }
    }

    /** Весь трафик телефона идёт через соединения этого приложения, поэтому хватает системного счётчика. */
    private fun counters(): Triple<Long, Long, Long> {
        val uid = Process.myUid()
        return Triple(TrafficStats.getUidRxBytes(uid), TrafficStats.getUidTxBytes(uid), SystemClock.elapsedRealtime())
    }

    // MARK: журнал и статистика

    private fun note(text: String) { if (options.logLevel != LogLevel.None) Journal.Connection.add(this, text) }

    private var meter: Triple<Long, Long, Long>? = null

    /** Дописывает в статистику всё, что прошло с прошлого раза. */
    private fun saveStatistics() {
        val from = meter ?: return
        val now = counters()
        meter = if (phase.isOn) now else null
        if (options.statistics) worker.submitSafely { Statistics.add(this, now.first - from.first, now.second - from.second, (now.third - from.third) / 1000) }
    }

    /** Изредка, пока телефон не спит: сохраняет статистику и следит за размером журналов. */
    private val chores: Runnable = object : Runnable {
        override fun run() {
            saveStatistics()
            worker.submitSafely { Journal.trim(this@DealVpnService) }
            main.postDelayed(this, CHORES)
        }
    }

    // MARK: уведомление

    private fun channel(id: String, name: String, quiet: Boolean = false) {
        if (Build.VERSION.SDK_INT < 26) return
        notifications.createNotificationChannel(NotificationChannel(id, name, NotificationManager.IMPORTANCE_DEFAULT).apply {
            setShowBadge(false)
            if (quiet) { setSound(null, null); enableVibration(false) }
        })
    }

    /** VPN отключился сам, а приложение закрыто. */
    private fun alert(text: String) {
        channel(ALERTS, tr("Отключение VPN", "VPN disconnects"))
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, ALERTS) else @Suppress("DEPRECATION") Notification.Builder(this)
        runCatching {
            notifications.notify(ALERT, builder.setSmallIcon(R.drawable.ic_status).setColor(BLUE)
                .setContentTitle(tr("VPN отключился", "VPN disconnected")).setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(openApp()).setAutoCancel(true).build())
        }
    }

    private fun showNotification(): Boolean {
        // Без звука, но на обычном уровне: тихие уведомления многие телефоны прячут.
        channel(CHANNEL, tr("Состояние VPN", "VPN status"), quiet = true)
        if (Build.VERSION.SDK_INT >= 26) notifications.deleteNotificationChannel("vpn")
        notifications.cancel(ALERT)
        val on = phase as? TunnelPhase.On
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this).setPriority(Notification.PRIORITY_LOW)
        builder.setSmallIcon(R.drawable.ic_status)
            .setColor(BLUE)
            .setContentTitle(if (on == null) tr("Подключаемся", "Connecting") else tr("VPN включён", "VPN is on"))
            .setContentText(plan?.name.orEmpty())
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, if (on == null) tr("Отменить", "Cancel") else tr("Отключить", "Disconnect"), stopIntent()).build())
        // Время в уведомлении идёт само, будить телефон ради него не нужно.
        if (on != null) builder.setUsesChronometer(true).setWhen(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - on.since))
        else builder.setShowWhen(false)
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return runCatching {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIFICATION, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            else startForeground(NOTIFICATION, builder.build())
        }.onFailure { if (BuildConfig.DEBUG) Log.e(TAG, "foreground", it) }.isSuccess
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)

    private fun stopIntent(): PendingIntent = PendingIntent.getService(
        this, 1, Intent(this, DealVpnService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)

    /** Текст ошибки для человека: подробности ядра ему не помогут. */
    private fun readable(error: Throwable): String =
        (error as? XrayCore.Failure)?.takeIf { it.forPeople }?.message
            ?: tr("Не удалось включить VPN. Попробуйте другой сервер.", "Could not turn on VPN. Try another server.")

    companion object {
        const val ACTION_START = "com.dealands.connect.START"
        const val ACTION_STOP = "com.dealands.connect.STOP"
        const val ACTION_BIND = "com.dealands.connect.BIND"
        private const val CHANNEL = "vpn-status"
        private const val ALERTS = "vpn-alerts"
        private const val NOTIFICATION = 1
        private const val ALERT = 2
        private const val BLUE = 0xFF2C5FE8.toInt()
        private const val CHORES = 5 * 60_000L
        private const val TAG = "DealVpn"

        /** Базы адресов ядро читает как обычные файлы, поэтому один раз на версию достаём их из APK. */
        fun geoData(context: Context): GeoData {
            val folder = File(context.filesDir, "geo")
            val stamp = File(folder, "version")
            val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
            if (runCatching { stamp.readText() }.getOrNull() != version) {
                folder.mkdirs()
                for (name in listOf("geosite.dat", "geoip.dat")) {
                    context.assets.open("geo/$name").use { from -> File(folder, name).outputStream().use(from::copyTo) }
                }
                stamp.writeText(version)
            }
            return GeoData(folder.path, knownGeo(context))
        }

        /** Названия списков без самих баз: этого хватает, чтобы проверить профиль на экране. */
        fun knownGeo(context: Context): Set<String> = context.assets.open("geo/index.txt").bufferedReader().useLines { it.toHashSet() }
    }
}
