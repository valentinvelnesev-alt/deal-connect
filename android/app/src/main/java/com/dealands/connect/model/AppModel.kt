package com.dealands.connect.model

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dealands.connect.BuildConfig
import com.dealands.connect.vpn.ProxyPing
import com.dealands.connect.vpn.SessionMark
import com.dealands.connect.vpn.Speed
import com.dealands.connect.vpn.TunnelLink
import com.dealands.connect.vpn.TunnelPhase
import com.dealands.connect.vpn.TunnelPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Ping {
    data object Measuring : Ping
    data class Time(val ms: Int) : Ping
    data object None : Ping
}

/** Устройства подписки на экране. */
sealed interface Devices {
    data object Loading : Devices
    data class Ready(val list: DeviceList) : Devices
    data class Failed(val text: String) : Devices
    /** Кабинет ещё не отвечает приложению: ведём человека туда. */
    data object Missing : Devices
}

/** Всё состояние приложения. Меняется только в главном потоке. */
class AppModel(private val context: Context) : CoroutineScope by MainScope() {
    var options by mutableStateOf(Vault.options)
        private set
    var subscription by mutableStateOf(if (Vault.link == null) null else Vault.loadCache())
        private set
    var phase by mutableStateOf<TunnelPhase>(SessionMark.read(context)?.let(TunnelPhase::On) ?: TunnelPhase.Off)
        private set
    var speed by mutableStateOf(Speed())
        private set
    var isLoading by mutableStateOf(false)
        private set
    /** Растёт после каждого удачного обновления подписки: кнопка на миг показывает галочку. */
    var refreshed by mutableStateOf(0)
        private set
    /** Одна строка об ошибке, показывается прямо на экране. */
    var problem by mutableStateOf<String?>(null)
        private set
    var selectedId by mutableStateOf(Vault.server)
        private set
    val pings = mutableStateMapOf<String, Ping>()
    var devices by mutableStateOf<Devices>(Devices.Loading)
        private set
    /** Профиль маршрутизации, который сейчас правят. */
    var draft by mutableStateOf<RoutingProfile?>(null)
    /** Профиль, который пришёл по ссылке: экран откроет его для просмотра. */
    var incoming by mutableStateOf<RoutingProfile?>(null)

    /** Экран показывает системный запрос разрешения на VPN. */
    var askPermission: ((Intent) -> Unit)? = null

    private val tunnel = TunnelLink(context)
    private var measuring: Job? = null
    private var measured = 0L
    /** Растёт при удалении подписки: ответ, который ещё идёт, уже не нужен. */
    private var epoch = 0
    private var restarting: Job? = null
    private var connecting: Job? = null
    /** План подключения пишется строго по очереди: последний выбор всегда побеждает. */
    private val files = Dispatchers.IO.limitedParallelism(1)
    private var sample = false
    val isSample get() = sample
    var firstPage: String? = null
        private set

    init {
        Lang.english = options.english
        tunnel.onPhase = ::enter
        tunnel.onSpeed = { speed = it }
    }

    /** Серверы, которые можно выбрать. Список на экране берёт ещё и строки-подписи, прямо из подписки. */
    val servers: List<Server> get() = subscription?.real.orEmpty()
    val selected: Server? get() = servers.firstOrNull { it.id == selectedId } ?: servers.firstOrNull()

    /** Приложение показали на экране. */
    fun appear() {
        if (sample) return
        tunnel.attach()
        checkUpdate(byHand = false)
        if (Vault.link == null) return
        Reminder.plan(context, options, subscription)
        launch {
            if (subscription?.isStale() != false) load(Vault.link)
            // За четверть часа телефон мог сменить сеть: старые цифры уже ничего не значат.
            if (servers.any { it.id !in pings } || SystemClock.elapsedRealtime() - measured > 15 * 60_000) measurePings()
        }
    }

    fun disappear() { if (!sample) tunnel.detach() }

    // MARK: настройки

    /** Меняет настройки и сохраняет. Если они касаются туннеля, включённый VPN сам переподключится. */
    fun change(edit: Options.() -> Options) {
        val old = options
        val new = old.edit()
        if (new == old) return
        options = new
        Vault.options = new
        Lang.english = new.english
        if (new.notifyEnd != old.notifyEnd) Reminder.plan(context, new, subscription)
        if (new.pingMethod != old.pingMethod || new.testUrl != old.testUrl) { forgetPings(); measurePings() }
        if (new.tunnelPart() != old.tunnelPart()) {
            // Несколько переключателей подряд дают одно переподключение, а не пять.
            restarting?.cancel()
            restarting = launch { delay(900); reconnect() }
            syncPlan()
        }
    }

    fun saveProfile(profile: RoutingProfile) = change {
        val known = profiles.any { it.id == profile.id }
        copy(profiles = if (known) profiles.map { if (it.id == profile.id) profile else it } else profiles + profile,
            profileId = if (known) profileId else profile.id, routing = routing || !known)
    }

    fun removeProfile(id: String) = change {
        copy(profiles = profiles.filter { it.id != id }, profileId = if (profileId == id) RoutingProfile.RUSSIA else profileId, routing = routing && profileId != id)
    }

    // MARK: подписка

    fun add(text: String) {
        val link = try {
            SubscriptionLoader.link(text)
        } catch (error: Problem) {
            problem = error.message
            return
        }
        launch {
            while (isLoading) delay(100)
            if (load(link)) {
                Vault.link = link
                devices = Devices.Loading
                forgetPings()
                measurePings()
            }
        }
    }

    fun refresh() {
        if (sample) { launch { isLoading = true; delay(1200); isLoading = false; refreshed++ }; return }
        launch { if (load(Vault.link) && servers.any { it.id !in pings }) measurePings() }
    }

    fun removeSubscription() {
        epoch++
        cancelConnect()
        if (phase.isActive) { phase = TunnelPhase.Stopping; tunnel.stop() }
        Vault.link = null
        choose(null)
        forgetPings()
        problem = null
        subscription = null
        devices = Devices.Loading
        Reminder.plan(context, options, null)
        launch(files) { Vault.saveCache(null); TunnelPlan.forget(context) }
    }

    private suspend fun load(link: String?): Boolean {
        if (link == null || isLoading) return false
        problem = null
        isLoading = true
        val agent = options.userAgent
        val mine = epoch
        try {
            val fresh = withContext(Dispatchers.IO) { SubscriptionLoader.load(link, Vault.deviceId, agent) }
            if (mine != epoch) return false
            launch(files) { runCatching { Vault.saveCache(fresh) } }
            val before = selected?.id
            subscription = fresh
            refreshed++
            // Сервер убрали из подписки: переходим на тот, который показан на экране. Иначе просто запоминаем новые ключи.
            if (before != null && selected?.id != before) reconnect()
            syncPlan()
            Reminder.plan(context, options, fresh)
            note("${tr("Подписка обновлена, серверов", "Subscription refreshed, servers")}: ${fresh.servers.size}")
            return true
        } catch (error: Problem) {
            if (mine != epoch) return false
            problem = error.message
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            problem = tr("Не получилось прочитать подписку. Попробуйте позже.", "Could not read the subscription. Try again later.")
        } finally {
            isLoading = false
        }
        note("${tr("Ошибка", "Error")}: $problem")
        return false
    }

    private fun note(text: String) {
        if (options.logLevel != LogLevel.None) launch(Dispatchers.IO) { Journal.Subscription.add(context, text) }
    }

    // MARK: устройства

    fun loadDevices() = withDevices { link -> DevicesApi.list(link, Vault.deviceId) }

    fun removeDevice(device: Device) {
        val shown = devices as? Devices.Ready ?: return
        // Строка исчезает сразу; если кабинет откажет, список загрузится заново.
        devices = Devices.Ready(shown.list.copy(devices = shown.list.devices - device))
        if (!sample) withDevices { link -> DevicesApi.remove(link, Vault.deviceId, device.id) }
    }

    private fun withDevices(work: (String) -> DeviceList) {
        if (sample) { if (devices !is Devices.Ready) devices = Devices.Ready(Sample.devices); return }
        val link = Vault.link ?: return
        launch {
            devices = try {
                Devices.Ready(withContext(Dispatchers.IO) { work(link) })
            } catch (_: DevicesApi.Missing) {
                Devices.Missing
            } catch (error: Problem) {
                Devices.Failed(error.message.orEmpty())
            } catch (_: Exception) {
                Devices.Missing
            }
        }
    }

    // MARK: подключение

    fun toggle() {
        when (phase) {
            TunnelPhase.Off -> connect()
            TunnelPhase.Stopping -> Unit
            else -> { cancelConnect(); phase = TunnelPhase.Stopping; tunnel.stop() }
        }
    }

    fun select(server: Server) {
        if (server.id == selected?.id) return
        choose(server.id)
        if (sample) return
        // Ошибка была про прежний сервер.
        problem = null
        syncPlan()
        reconnect()
    }

    /** Ответ на системный запрос: [granted] — пользователь разрешил VPN. */
    fun permission(granted: Boolean) {
        if (granted) connect() else problem = tr("Без разрешения телефон не даст включить VPN.", "The phone won't turn on VPN without this permission.")
    }

    /** Разрешили уведомления. */
    fun notificationsAllowed() = tunnel.showNotification()

    private fun choose(id: String?) {
        selectedId = id
        Vault.server = id
    }

    /** Нажали «Отменить» раньше, чем план дописался: включать VPN уже не нужно. */
    private fun cancelConnect() { restarting?.cancel(); connecting?.cancel() }

    /** Постоянный VPN телефон поднимает сам, по сохранённому плану: в нём должны быть нынешние сервер и настройки. */
    private fun syncPlan() {
        if (sample) return
        val server = selected ?: return
        val plan = TunnelPlan(server.title, server.source, options)
        launch(files) { runCatching { TunnelPlan.refresh(context, plan) } }
    }

    private fun reconnect() { if (phase.isActive && !sample) connect() }

    private fun connect() {
        val server = selected ?: return
        problem = null
        val question = try {
            VpnService.prepare(context)
        } catch (_: Exception) {
            problem = tr("На этом телефоне VPN отключён производителем.", "VPN is disabled on this phone by its manufacturer.")
            return
        }
        if (question != null) {
            askPermission?.invoke(question)
            return
        }
        phase = TunnelPhase.Connecting
        val plan = TunnelPlan(server.title, server.source, options)
        connecting?.cancel()
        connecting = launch {
            try {
                withContext(files) { plan.save(context) }
                tunnel.start()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                enter(TunnelPhase.Off, tr("Не удалось включить VPN. Попробуйте ещё раз.", "Could not turn on VPN. Try again."))
            }
        }
    }

    private fun enter(next: TunnelPhase, text: String?) {
        if (text != null) problem = text else if (next.isOn) problem = null
        if (next == phase) return
        phase = next
        if (!next.isOn) speed = Speed()
    }

    // MARK: пинг

    val isMeasuring get() = pings.values.any { it == Ping.Measuring }

    private fun forgetPings() { measuring?.cancel(); pings.clear() }

    /** Соединения приложения идут мимо туннеля, поэтому замер верен и при включённом VPN. */
    fun measurePings() {
        val list = servers
        if (sample || list.isEmpty() || measuring?.isActive == true) return
        measured = SystemClock.elapsedRealtime()
        pings.keys.retainAll(list.map(Server::id).toSet())
        val method = options.pingMethod
        val timeout = options.pingTimeout * 1000
        val url = options.testUrl
        for (server in list) pings[server.id] = Ping.Measuring
        measuring = launch {
            if (method.throughProxy) return@launch measureThroughProxy(list, url, method == PingMethod.Head, timeout)
            // Не больше восьми сразу: очередь соединений на слабом телефоне исказила бы время.
            val pool = Dispatchers.IO.limitedParallelism(8)
            val fake = async(Dispatchers.IO) { method == PingMethod.Tcp && Pinger.isIntercepted() }
            val doubtful = list.map { server ->
                async {
                    val time = withContext(pool) { if (method == PingMethod.Icmp) Pinger.icmp(server.host, timeout) else Pinger.tcp(server.host, server.port, timeout) }
                    if (fake.await()) server else { show(server, time); null }
                }
            }.awaitAll().filterNotNull()
            // Вместо сервера отвечает сама сеть: честное время даёт только запрос через сервер.
            if (doubtful.isNotEmpty()) measureThroughProxy(doubtful, url, head = true, timeout)
        }
    }

    private suspend fun measureThroughProxy(list: List<Server>, url: String, head: Boolean, timeout: Int) = coroutineScope {
        try {
            withContext(Dispatchers.IO) {
                ProxyPing.measure(list.map(Server::source), url, head, timeout) { index, time -> this@coroutineScope.launch { show(list[index], time) } }
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
        }
        for (server in list) if (pings[server.id] == Ping.Measuring) show(server, null)
    }

    private fun show(server: Server, time: Int?) { pings[server.id] = time?.let(Ping::Time) ?: Ping.None }

    // MARK: обновление приложения

    var update by mutableStateOf<Update?>(null)
        private set
    /** Доля скачанного, пока идёт загрузка. */
    var updateProgress by mutableStateOf<Float?>(null)
        private set
    var updateProblem by mutableStateOf<String?>(null)
        private set
    /** Проверили по просьбе человека, новее ничего нет. */
    var upToDate by mutableStateOf(false)
        private set
    /** Проверить не вышло: нет связи с сайтом. */
    var updateFailed by mutableStateOf(false)
        private set

    fun checkUpdate(byHand: Boolean) {
        if (sample) { upToDate = byHand; return }
        val now = System.currentTimeMillis()
        if (!byHand && now - Vault.updateChecked in 0 until 12 * 3_600_000L) return
        launch {
            updateFailed = false
            val found = try {
                withContext(Dispatchers.IO) { Update.check(BuildConfig.VERSION_CODE) }
            } catch (_: Exception) {
                // Без связи проверку не засчитываем: повторим при следующем открытии.
                upToDate = false
                updateFailed = byHand
                return@launch
            }
            Vault.updateChecked = now
            upToDate = byHand && found == null
            // «Позже» откладывает эту версию на три дня.
            if (found != null && (byHand || Vault.updateLater != found.code || now > Vault.updateLaterUntil)) update = found
        }
    }

    fun postponeUpdate() {
        val current = update ?: return
        Vault.updateLater = current.code
        Vault.updateLaterUntil = System.currentTimeMillis() + 3 * 86_400_000L
        update = null
        updateProblem = null
    }

    fun installUpdate() {
        val current = update ?: return
        if (updateProgress != null) return
        updateProblem = null
        updateProgress = 0f
        launch {
            try {
                withContext(Dispatchers.IO) {
                    var last = 0L
                    val file = Update.download(context, current) { part ->
                        val now = SystemClock.elapsedRealtime()
                        if (now - last > 80) { last = now; launch(Dispatchers.Main) { if (updateProgress != null) updateProgress = part } }
                    }
                    Update.install(context, file)
                }
            } catch (_: Exception) {
                updateProblem = tr("Не получилось скачать. Попробуйте позже.", "Download failed. Try again later.")
            } finally {
                updateProgress = null
            }
        }
    }

    // MARK: отладка

    /** Придуманное состояние для скриншотов и проверок, только в отладочной и замерочной сборках. */
    fun show(kind: String, state: String?, page: String?) {
        if (!BuildConfig.SAMPLES) return
        firstPage = page
        sample = true
        subscription = Sample.subscription(kind)
        devices = Devices.Ready(Sample.devices)
        pings.putAll(Sample.pings(servers))
        problem = if (state == "problem") tr("Сервер не отвечает. Выберите другой или попробуйте позже.", "The server is not responding. Choose another or try later.") else null
        update = if (state == "update") Sample.update else null
        phase = when (state) {
            "on" -> TunnelPhase.On(SystemClock.elapsedRealtime() - 754_000)
            "connecting" -> TunnelPhase.Connecting
            else -> TunnelPhase.Off
        }
        if (state == "on") speed = Speed(down = 5_900_000, up = 310_000)
    }

    /** Название модели, версия системы и номер устройства для раздела «О приложении». */
    val phoneName get() = SubscriptionLoader.deviceName()
    val phoneSystem get() = "Android ${Build.VERSION.RELEASE}"
}
