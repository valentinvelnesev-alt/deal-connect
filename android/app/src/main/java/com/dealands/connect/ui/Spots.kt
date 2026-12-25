package com.dealands.connect.ui

import android.Manifest
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dealands.connect.BuildConfig
import com.dealands.connect.R
import com.dealands.connect.model.Agent
import com.dealands.connect.model.AppModel
import com.dealands.connect.model.Devices
import com.dealands.connect.model.LogLevel
import com.dealands.connect.model.Options
import com.dealands.connect.model.PingMethod
import com.dealands.connect.model.Plural
import com.dealands.connect.model.Sample
import com.dealands.connect.model.Statistics
import com.dealands.connect.model.TextSize
import com.dealands.connect.model.ThemeChoice
import com.dealands.connect.model.Vault
import com.dealands.connect.model.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date

@Composable
fun SpotPage(model: AppModel, spot: Spot, edges: Edges, back: (() -> Unit)?, open: (Spot) -> Unit, accept: (String) -> Unit, scan: () -> Unit) = when (spot) {
    Spot.Subscription -> SubscriptionPage(model, edges, back)
    Spot.Routing -> RoutingPage(model, edges, back, open, accept, scan)
    Spot.Profile -> ProfilePage(model, edges, back ?: {})
    Spot.Apps -> AppsPage(model, edges, back)
    Spot.Ping -> PingPage(model, edges, back)
    Spot.Look -> LookPage(model, edges, back)
    Spot.Notifications -> NotificationsPage(model, edges, back)
    Spot.Other -> OtherPage(model, edges, back, open)
    Spot.Stats -> StatsPage(model, edges, back)
    Spot.Logs -> LogsPage(model, edges, back)
    Spot.Agent -> AgentPage(model, edges, back)
    Spot.About -> AboutPage(model, edges, back)
}

fun Context.copy(text: String) {
    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Deal Connect", text))
}

fun Context.pasted(): String =
    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()

fun Context.share(text: String) {
    runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

// MARK: подписка

@Composable
private fun SubscriptionPage(model: AppModel, edges: Edges, back: (() -> Unit)?) {
    val subscription = model.subscription ?: return
    val p = ink
    val links = LocalUriHandler.current
    val sheet = LocalSheet.current
    val expired = subscription.isExpired()
    LaunchedEffect(Unit) { model.loadDevices() }
    SubPage(tr("Подписка", "Subscription"), edges, back, { RefreshButton(model.isLoading, model.refreshed) { model.refresh(); model.loadDevices() } }) {
        Column(Modifier.fillMaxWidth().card().padding(20.dp)) {
            val days = subscription.daysLeft()
            if (days != null && !expired) Row {
                Words("$days", display(46, p.ink, FontWeight.Black), Modifier.alignByBaseline(), lines = 1)
                Words(Plural.days(days), display(18, p.ink2, FontWeight.Bold), Modifier.alignByBaseline().padding(start = 9.dp), lines = 1)
            } else FitWords(headline(subscription), display(22, p.ink))
            Words(termLine(subscription), text(15, p.ink2, FontWeight.Medium), Modifier.padding(top = 3.dp))
            Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Words(tr("Трафик", "Traffic"), text(15, p.ink2, FontWeight.Medium), Modifier.weight(1f))
                val used = Format.size(subscription.used)
                Words(if (subscription.limit > 0) "$used ${tr("из", "of")} ${Format.size(subscription.limit)}" else "$used, ${tr("без лимита", "unlimited")}", text(15, p.ink))
            }
            if (subscription.limit > 0) Box(Modifier.padding(top = 10.dp)) { Bar(subscription.used.toFloat() / subscription.limit) }
            model.problem?.let { Words(it, text(14, p.danger), Modifier.padding(top = 12.dp)) }
            Wide(if (expired) tr("Продлить", "Renew") else tr("Личный кабинет", "Your account"), Modifier.padding(top = 18.dp), main = true) { links.open(Links.CABINET) }
        }
        DevicesGroup(model)
        Group {
            Item(tr("Удалить подписку", "Remove subscription"), Icon.Trash, color = p.danger, trail = null) {
                sheet.ask(
                    tr("Удалить подписку?", "Remove subscription?"),
                    tr("Серверы исчезнут из приложения, VPN отключится. Сама подписка останется, её можно добавить снова по ссылке.", "Servers disappear from the app and VPN turns off. The subscription itself stays, you can add it again with the link."),
                    tr("Удалить", "Remove"),
                ) { model.removeSubscription() }
            }
        }
    }
}

@Composable
private fun DevicesGroup(model: AppModel) {
    val sheet = LocalSheet.current
    val links = LocalUriHandler.current
    val state = model.devices
    val title = tr("Устройства", "Devices") + if (state is Devices.Ready && state.list.limit > 0) " · ${state.list.devices.size} ${tr("из", "of")} ${state.list.limit}" else ""
    Group(title) {
        when (state) {
            Devices.Loading -> Item(tr("Загружаем список", "Loading"), Icon.Phone, trail = null, onClick = null)
            Devices.Missing -> Item(tr("Управлять устройствами", "Manage devices"), Icon.Phone, detail = tr("В личном кабинете", "In your account"), trail = { Glyph(Icon.Outside, ink.ink3, 17.dp, 2.4f) }) { links.open(Links.CABINET) }
            is Devices.Failed -> Item(state.text, Icon.Phone, trail = { Glyph(Icon.Refresh, ink.ink3, 18.dp, 2.4f) }) { model.loadDevices() }
            is Devices.Ready -> if (state.list.devices.isEmpty()) Item(tr("Пока ни одного", "None yet"), Icon.Phone, trail = null, onClick = null)
            else state.list.devices.forEachIndexed { index, device ->
                if (index > 0) Hairline()
                val system = listOfNotNull(tr("Это устройство", "This device").takeIf { device.isThis }, device.system.ifEmpty { null }).joinToString(" · ")
                Item(device.name, Icon.Phone, detail = system.ifEmpty { null }, onClick = null, trail = {
                    // Себя не удаляем: при следующем обновлении телефон всё равно записался бы снова.
                    if (!device.isThis) Box(
                        Modifier.press {
                            sheet.ask(
                                tr("Удалить ${device.name}?", "Remove ${device.name}?"),
                                tr("Место освободится для другого устройства.", "This frees a slot for another device."),
                                tr("Удалить", "Remove"),
                            ) { model.removeDevice(device) }
                        }.semantics { contentDescription = tr("Удалить", "Remove") }.size(44.dp),
                        contentAlignment = Alignment.Center,
                    ) { Glyph(Icon.Trash, ink.ink3, 20.dp) }
                })
            }
        }
    }
}

// MARK: пинг

@Composable
private fun PingPage(model: AppModel, edges: Edges, back: (() -> Unit)?) {
    val options = model.options
    var url by rememberSaveable { mutableStateOf(options.testUrl) }
    val good = Options.cleanUrl(url) != null
    val save by rememberUpdatedState { Options.cleanUrl(url)?.let { model.change { copy(testUrl = it) } } }
    DisposableEffect(Unit) { onDispose { save() } }
    // Палец на ползунке ещё движется: сохраняем, когда остановился.
    var seconds by remember { mutableStateOf(options.pingTimeout) }
    LaunchedEffect(seconds) { delay(250); model.change { copy(pingTimeout = seconds) } }
    DisposableEffect(Unit) { onDispose { model.change { copy(pingTimeout = seconds) } } }
    SubPage(tr("Пинг", "Ping"), edges, back) {
        Group(tr("Как проверять", "Method")) {
            PingMethod.entries.forEachIndexed { index, method ->
                if (index > 0) Hairline()
                Choice(methodName(method), when (method) {
                    PingMethod.Tcp -> tr("Быстро: время соединения с сервером", "Fast: time to connect to the server")
                    PingMethod.Icmp -> tr("Обычный ping, некоторые серверы на него не отвечают", "Classic ping, some servers ignore it")
                    PingMethod.Get -> tr("Открывает страницу через сервер, самый честный", "Opens a page through the server, the most honest")
                    PingMethod.Head -> tr("То же, но без загрузки страницы", "The same without loading the page")
                }, options.pingMethod == method) { model.change { copy(pingMethod = method) } }
            }
        }
        Group {
            Row(Modifier.padding(top = 12.dp)) {
                Words(tr("Ждать ответа", "Timeout"), text(16, ink.ink), Modifier.weight(1f))
                Words("$seconds ${tr("с", "s")}", text(16, ink.accent).copy(fontFeatureSettings = "tnum"))
            }
            Slider(seconds, Options.TIMEOUTS, tr("Ждать ответа, секунд", "Timeout, seconds")) { seconds = it }
        }
        Group(tr("Адрес проверки", "Test address"), if (good) tr("Нужен для пинга через прокси и проверки при подключении.", "Used for proxy ping and the check on connect.") else null) {
            Input(url, Options.TEST_URL, Modifier.padding(top = 10.dp, bottom = if (url == Options.TEST_URL && good) 10.dp else 0.dp), onDone = { save() }) { url = it.take(500) }
            if (!good) Words(tr("Адрес должен начинаться с https://", "The address must start with https://"), text(13, ink.danger), Modifier.padding(top = 8.dp, start = 4.dp))
            if (url != Options.TEST_URL) Item(tr("Вернуть обычный", "Restore default"), color = ink.accent, trail = null) { url = Options.TEST_URL; save() }
        }
    }
}

// MARK: вид и язык

@Composable
private fun LookPage(model: AppModel, edges: Edges, back: (() -> Unit)?) {
    val options = model.options
    SubPage(tr("Вид и язык", "Look and language"), edges, back) {
        Group(tr("Тема", "Theme")) {
            Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (choice in ThemeChoice.entries) {
                    val active = options.theme == choice
                    Column(
                        Modifier.weight(1f).semantics { selected = active }.press(role = Role.RadioButton) { model.change { copy(theme = choice) } },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Preview(choice, active)
                        FitWords(themeName(choice), text(13, if (active) ink.accent else ink.ink2), center = true)
                    }
                }
            }
        }
        Group(tr("Размер текста", "Text size")) {
            Segments(listOf(TextSize.Small to tr("Мелкий", "Small"), TextSize.Normal to tr("Обычный", "Normal"), TextSize.Large to tr("Крупный", "Large")), options.textSize, Modifier.padding(vertical = 12.dp)) {
                model.change { copy(textSize = it) }
            }
        }
        Group("Язык · Language") {
            Segments(listOf(false to "Русский", true to "English"), options.english, Modifier.padding(vertical = 12.dp)) { model.change { copy(english = it) } }
        }
    }
}

/** Маленький экран в выбранной теме. «Как в системе» показывает обе половины. */
@Composable
private fun Preview(choice: ThemeChoice, active: Boolean) {
    val shape = RoundedCornerShape(18.dp)
    val light = Color(0xFFE9EFFC)
    val dark = Color(0xFF171A21)
    val fill = when (choice) {
        ThemeChoice.Light -> Brush.horizontalGradient(listOf(light, light))
        ThemeChoice.Dark -> Brush.horizontalGradient(listOf(dark, dark))
        ThemeChoice.System -> Brush.horizontalGradient(0f to light, 0.5f to light, 0.5f to dark, 1f to dark)
    }
    Box(Modifier.background(if (active) Helmet.brush else Brush.verticalGradient(listOf(ink.hairline, ink.hairline)), shape).height(94.dp).padding(if (active) 2.5.dp else 1.dp)) {
        Column(Modifier.fillMaxSize().background(fill, shape).padding(12.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
            Spacer(Modifier.size(34.dp).background(Brush.verticalGradient(listOf(Helmet.high.copy(alpha = 0.35f), Helmet.low.copy(alpha = 0.35f))), CircleShape))
            Spacer(Modifier.fillMaxWidth().height(14.dp).background(Helmet.brush, Pill))
        }
    }
}

// MARK: уведомления

@Composable
private fun NotificationsPage(model: AppModel, edges: Edges, back: (() -> Unit)?) {
    val options = model.options
    val context = LocalContext.current
    fun enabled() = Build.VERSION.SDK_INT < 24 || (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).areNotificationsEnabled()
    // Разрешение могли поменять в настройках телефона, пока приложение было свёрнуто.
    val owner = LocalLifecycleOwner.current
    val allowed by produceState(enabled()) { owner.whileShown { while (true) { value = enabled(); delay(700) } } }
    fun settings() {
        val page = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        runCatching { context.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Второй раз система может уже не спросить, тогда остаются её настройки.
        if (granted) model.notificationsAllowed() else settings()
    }
    SubPage(tr("Уведомления", "Notifications"), edges, back) {
        if (!allowed) Column(Modifier.fillMaxWidth().card().padding(20.dp), Arrangement.spacedBy(6.dp)) {
            Words(tr("Уведомления выключены", "Notifications are off"), text(17, ink.ink, FontWeight.Bold))
            Words(tr("Телефон не показывает ни состояние VPN, ни напоминания.", "The phone hides both VPN status and reminders."), text(14, ink.ink2, FontWeight.Medium))
            Wide(tr("Включить", "Turn on"), Modifier.padding(top = 10.dp), main = true) {
                if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) request.launch(Manifest.permission.POST_NOTIFICATIONS)
                else settings()
            }
        }
        Group(note = tr("Пока VPN включён, в шторке видно сервер, время и кнопку отключения.", "While VPN is on, the shade shows the server, time and a disconnect button.")) {
            Toggle(tr("VPN отключился сам", "VPN dropped"), tr("Если соединение прервалось, а приложение закрыто", "When the connection ends while the app is closed"), options.notifyDrop && allowed, allowed) { model.change { copy(notifyDrop = it) } }
            Hairline()
            Toggle(tr("Подписка заканчивается", "Subscription is ending"), tr("За три дня, за день и в день окончания", "Three days before, one day before and on the day"), options.notifyEnd && allowed, allowed) { model.change { copy(notifyEnd = it) } }
        }
    }
}

// MARK: другие настройки

@Composable
private fun OtherPage(model: AppModel, edges: Edges, back: (() -> Unit)?, open: (Spot) -> Unit) {
    val options = model.options
    val context = LocalContext.current
    SubPage(tr("Другие настройки", "Other settings"), edges, back) {
        Group {
            Item(tr("Статистика", "Statistics"), Icon.Chart, value = if (options.statistics) tr("Включена", "On") else tr("Выключена", "Off")) { open(Spot.Stats) }
            Hairline()
            Item(tr("Журналы", "Logs"), Icon.Log, value = levelName(options.logLevel)) { open(Spot.Logs) }
            Hairline()
            Item("User-Agent", Icon.Badge, value = agentName(options.agent)) { open(Spot.Agent) }
        }
        if (Build.VERSION.SDK_INT >= 24) Group(note = tr("В настройках телефона можно включить постоянный VPN: он будет подниматься сам после перезагрузки.", "Phone settings have always-on VPN: it starts by itself after a reboot.")) {
            Item(tr("Постоянный VPN", "Always-on VPN"), Icon.Shield, trail = { Glyph(Icon.Outside, ink.ink3, 17.dp, 2.4f) }) {
                runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }
}

internal fun levelName(level: LogLevel) = if (level == LogLevel.None) tr("Выключены", "Off") else level.name

private fun agentName(agent: Agent) = when (agent) {
    Agent.Deal -> "Deal Connect"
    Agent.Happ -> "Happ"
    Agent.V2rayNG -> "v2rayNG"
    Agent.Own -> tr("Свой", "Custom")
}

@Composable
private fun AgentPage(model: AppModel, edges: Edges, back: (() -> Unit)?) {
    val options = model.options
    var own by rememberSaveable { mutableStateOf(options.ownAgent) }
    val save by rememberUpdatedState { model.change { copy(ownAgent = own.filter { it in ' '..'~' }.trim()) } }
    DisposableEffect(Unit) { onDispose { save() } }
    SubPage("User-Agent", edges, back) {
        Group(note = tr("Так приложение представляется серверу подписок. Если серверы загружаются, менять ничего не нужно.", "This is how the app introduces itself to the subscription server. If servers load fine, leave it as is.")) {
            Agent.entries.forEachIndexed { index, agent ->
                if (index > 0) Hairline()
                Choice(agentName(agent), agent.value.ifEmpty { null }, options.agent == agent) { model.change { copy(agent = agent) } }
            }
            if (options.agent == Agent.Own) Input(own, "MyClient/1.0", Modifier.padding(bottom = 12.dp), onDone = { save() }) { own = it.take(200) }
        }
    }
}

// MARK: статистика

@Composable
private fun StatsPage(model: AppModel, edges: Edges, back: (() -> Unit)?) {
    val context = LocalContext.current
    val sheet = LocalSheet.current
    var turn by remember { mutableStateOf(0) }
    val owner = LocalLifecycleOwner.current
    val days by produceState(emptyList<Statistics.Day>(), turn) {
        owner.whileShown { while (true) { value = withContext(Dispatchers.IO) { if (model.isSample) Sample.days() else Statistics.days(context, 30) }; delay(5000) } }
    }
    SubPage(tr("Статистика", "Statistics"), edges, back) {
        Group {
            Toggle(tr("Считать трафик", "Count traffic"), tr("И показывать скорость на главном экране", "And show speed on the home screen"), model.options.statistics) { model.change { copy(statistics = it) } }
        }
        val used = days.filter { it.total > 0 || it.seconds > 0 }
        if (used.isEmpty()) {
            if (days.isNotEmpty()) Words(tr("Здесь появится трафик за последние 30 дней.", "Traffic for the last 30 days will appear here."), text(14, ink.ink3, FontWeight.Medium), Modifier.padding(horizontal = 18.dp))
            return@SubPage
        }
        Column(Modifier.fillMaxWidth().card().padding(20.dp), Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Figure(tr("Сегодня", "Today"), Format.size(days.last().total), Modifier.weight(1f))
                Figure(tr("За 30 дней", "30 days"), Format.size(days.sumOf { it.total }), Modifier.weight(1f))
            }
            Week(days.takeLast(7))
        }
        Group {
            Pair2(tr("Скачано", "Downloaded"), Format.size(days.sumOf { it.down }))
            Hairline()
            Pair2(tr("Отправлено", "Uploaded"), Format.size(days.sumOf { it.up }))
            Hairline()
            Pair2(tr("Время под VPN", "Time on VPN"), Format.duration(days.sumOf { it.seconds }))
        }
        Group {
            Item(tr("Сбросить статистику", "Reset statistics"), Icon.Trash, color = ink.danger, trail = null) {
                sheet.ask(tr("Сбросить статистику?", "Reset statistics?"), tr("Все накопленные цифры исчезнут.", "All collected numbers will be erased."), tr("Сбросить", "Reset")) { Statistics.clear(context); turn++ }
            }
        }
    }
}

@Composable
private fun Figure(name: String, value: String, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(2.dp)) {
    Words(name, text(13, ink.ink3))
    FitWords(value, display(20, ink.ink))
}

@Composable
private fun Pair2(name: String, value: String) = Row(Modifier.padding(vertical = 15.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Words(name, text(16, ink.ink), Modifier.weight(1f))
    Words(value, text(16, ink.ink2, FontWeight.Medium))
}

/** Последние семь дней столбиками. */
@Composable
private fun Week(days: List<Statistics.Day>) {
    val most = days.maxOf { it.total }.coerceAtLeast(1)
    val names = SimpleDateFormat("EE", Format.locale)
    Row(Modifier.fillMaxWidth().height(116.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        days.forEachIndexed { index, day ->
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = Format.size(day.total) }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Spacer(Modifier.fillMaxWidth().fillMaxHeight((day.total.toFloat() / most).coerceIn(0.04f, 1f)).background(if (index == days.lastIndex) Helmet.brush else Brush.verticalGradient(listOf(Helmet.high.copy(alpha = 0.45f), Helmet.high.copy(alpha = 0.3f))), RoundedCornerShape(8.dp)))
                }
                Words(names.format(Date(day.time)), text(12, if (index == days.lastIndex) ink.accent else ink.ink3), lines = 1)
            }
        }
    }
}

// MARK: о приложении

@Composable
private fun AboutPage(model: AppModel, edges: Edges, back: (() -> Unit)?) {
    val links = LocalUriHandler.current
    val context = LocalContext.current
    val checked = model.upToDate
    SubPage(tr("О приложении", "About"), edges, back) {
        Column(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            androidx.compose.foundation.Image(androidx.compose.ui.graphics.ImageBitmap.imageResource(R.drawable.logo), null, Modifier.size(76.dp).clip(RoundedCornerShape(22.dp)))
            Words("Deal Connect", display(20, ink.ink))
        }
        Group {
            Item(tr("Версия приложения", "App version"), value = BuildConfig.VERSION_NAME, detail = if (model.updateFailed) tr("Не получилось проверить", "Could not check") else if (checked) tr("Новее пока нет", "You have the latest") else null, trail = { Glyph(Icon.Refresh, ink.ink3, 17.dp, 2.4f) }) { model.checkUpdate(byHand = true) }
            Hairline()
            Item(tr("Версия Xray", "Xray version"), value = BuildConfig.XRAY_VERSION, trail = null, onClick = null)
            Hairline()
            Item(tr("Версия API", "API version"), value = BuildConfig.CORE_API.toString(), trail = null, onClick = null)
        }
        Group {
            for ((index, line) in listOf(
                Triple(tr("Условия использования", "Terms of use"), Icon.Log, Links.TERMS), Triple(tr("Политика конфиденциальности", "Privacy policy"), Icon.Shield, Links.PRIVACY),
                Triple(tr("Telegram-канал", "Telegram channel"), Icon.Channel, Links.CHANNEL), Triple(Links.MAIL, Icon.Mail, "mailto:${Links.MAIL}"),
            ).withIndex()) {
                if (index > 0) Hairline()
                Item(line.first, line.second, trail = { Glyph(Icon.Outside, ink.ink3, 17.dp, 2.4f) }) { links.open(line.third) }
            }
        }
        Group(tr("Устройство", "Device")) {
            Item(tr("Модель", "Model"), value = model.phoneName, trail = null, onClick = null)
            Hairline()
            Item(tr("Система", "System"), value = model.phoneSystem, trail = null, onClick = null)
            Hairline()
            var copied by remember { mutableStateOf(false) }
            LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
            Item("HWID", detail = Vault.deviceId, trail = { Glyph(if (copied) Icon.Check else Icon.Copy, if (copied) ink.mint else ink.ink3, 18.dp) }) { context.copy(Vault.deviceId); copied = true }
        }
    }
}

