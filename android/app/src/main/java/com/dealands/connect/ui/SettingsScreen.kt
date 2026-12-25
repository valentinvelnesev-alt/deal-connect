package com.dealands.connect.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dealands.connect.BuildConfig
import com.dealands.connect.model.AppModel
import com.dealands.connect.model.AppsMode
import com.dealands.connect.model.PingMethod
import com.dealands.connect.model.Plural
import com.dealands.connect.model.RoutingProfile
import com.dealands.connect.model.Subscription
import com.dealands.connect.model.ThemeChoice
import com.dealands.connect.model.tr

/** Список настроек. [active] подсвечен, когда справа открыта его страница. */
@Composable
fun SettingsScreen(model: AppModel, edges: Edges, active: Spot?, open: (Spot) -> Unit) {
    val subscription = model.subscription ?: return
    val options = model.options
    val links = LocalUriHandler.current
    Box(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = edges.top + 10.dp, bottom = edges.bottom + 20.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 560.dp).padding(horizontal = 20.dp)) {
            PeekHeader(tr("Настройки", "Settings"), if (subscription.isExpired()) Pose.Expired else Pose.Shield) {}
            Plan(subscription) { open(Spot.Subscription) }
            Spacer(Modifier.height(18.dp))
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Group(tr("Подключение", "Connection")) {
                    Item(tr("Маршрутизация", "Routing"), Icon.Route, value = options.profile?.let(::nameOf) ?: tr("Выкл.", "Off"), active = active == Spot.Routing) { open(Spot.Routing) }
                    Hairline()
                    Item(tr("Приложения", "Apps"), Icon.Apps, value = appsLabel(options.appsMode, options.apps.size), active = active == Spot.Apps) { open(Spot.Apps) }
                    Hairline()
                    Item(tr("Пинг", "Ping"), Icon.Gauge, value = methodName(options.pingMethod), active = active == Spot.Ping) { open(Spot.Ping) }
                }
                Group(tr("Приложение", "App")) {
                    Item(tr("Вид и язык", "Look and language"), Icon.Look, value = themeName(options.theme), active = active == Spot.Look) { open(Spot.Look) }
                    Hairline()
                    Item(tr("Уведомления", "Notifications"), Icon.Bell, active = active == Spot.Notifications) { open(Spot.Notifications) }
                    Hairline()
                    Item(tr("Поддержка", "Support"), Icon.Chat, trail = { Glyph(Icon.Outside, ink.ink3, 17.dp, 2.4f) }) { links.open(subscription.support ?: Links.SUPPORT) }
                }
                Group {
                    Item(tr("Другие настройки", "Other settings"), Icon.Sliders, active = active == Spot.Other) { open(Spot.Other) }
                    Hairline()
                    Item(tr("О приложении", "About"), Icon.Info, value = BuildConfig.VERSION_NAME, active = active == Spot.About) { open(Spot.About) }
                }
            }
        }
    }
}

/** Подписка одной карточкой: сколько осталось и до какого числа. */
@Composable
private fun Plan(subscription: Subscription, onClick: () -> Unit) {
    val p = ink
    Row(
        Modifier.fillMaxWidth().press(label = tr("Открыть подписку", "Open subscription"), onClick = onClick).card().padding(start = 20.dp, end = 18.dp, top = 16.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            FitWords(headline(subscription), display(21, p.ink))
            Words(termLine(subscription), text(14, p.ink2, FontWeight.Medium))
        }
        Glyph(Icon.Forward, p.ink3, 17.dp, 2.8f)
    }
}

internal fun headline(subscription: Subscription): String {
    val days = subscription.daysLeft()
    return when {
        subscription.isExpired() -> tr("Подписка закончилась", "Subscription ended")
        days != null -> tr("Осталось $days ${Plural.days(days)}", "$days ${Plural.days(days)} left")
        else -> tr("Подписка активна", "Subscription active")
    }
}

internal fun termLine(subscription: Subscription): String {
    val expires = subscription.expires ?: return tr("Действует бессрочно", "Never expires")
    return "${if (subscription.isExpired()) tr("Действовала до", "Was valid until") else tr("Действует до", "Valid until")} ${Format.date(expires)}"
}

@Composable
internal fun Bar(part: Float) = Box(Modifier.fillMaxWidth().height(7.dp).background(ink.chip, Pill)) {
    Box(Modifier.fillMaxWidth(part.coerceIn(0.02f, 1f)).height(7.dp).background(Helmet.brush, Pill))
}

internal fun nameOf(profile: RoutingProfile): String = when (profile.id) {
    RoutingProfile.RUSSIA -> tr("Россия без VPN", "Russia without VPN")
    RoutingProfile.ADS -> tr("Без рекламы", "No ads")
    else -> profile.name.ifBlank { tr("Без названия", "Untitled") }
}

internal fun appsLabel(mode: AppsMode, count: Int): String = when {
    mode == AppsMode.All || count == 0 -> tr("Все", "All")
    mode == AppsMode.Only -> tr("Только $count", "Only $count")
    else -> tr("Кроме $count", "Except $count")
}

internal fun methodName(method: PingMethod): String = when (method) {
    PingMethod.Tcp -> "TCP"
    PingMethod.Icmp -> "ICMP"
    PingMethod.Get -> tr("Прокси GET", "Proxy GET")
    PingMethod.Head -> tr("Прокси HEAD", "Proxy HEAD")
}

internal fun themeName(theme: ThemeChoice): String = when (theme) {
    ThemeChoice.System -> tr("Как в системе", "System")
    ThemeChoice.Light -> tr("Светлая", "Light")
    ThemeChoice.Dark -> tr("Тёмная", "Dark")
}

/** Ссылка без браузера или нужного приложения не должна закрывать наше. */
internal fun androidx.compose.ui.platform.UriHandler.open(address: String) { runCatching { openUri(address) } }
