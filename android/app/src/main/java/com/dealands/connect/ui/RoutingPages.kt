package com.dealands.connect.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dealands.connect.model.Address
import com.dealands.connect.model.AppModel
import com.dealands.connect.model.AppsMode
import com.dealands.connect.model.Journal
import com.dealands.connect.model.LogLevel
import com.dealands.connect.model.RoutingProfile
import com.dealands.connect.model.tr
import com.dealands.connect.vpn.DealVpnService
import com.dealands.connect.vpn.GeoData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// MARK: профили

@Composable
internal fun RoutingPage(model: AppModel, edges: Edges, back: (() -> Unit)?, open: (Spot) -> Unit, accept: (String) -> Unit, scan: () -> Unit) {
    val options = model.options
    val sheet = LocalSheet.current
    val context = LocalContext.current
    var problem by remember { mutableStateOf<String?>(null) }
    fun edit(profile: RoutingProfile) { model.draft = profile; open(Spot.Profile) }
    SubPage(tr("Маршрутизация", "Routing"), edges, back) {
        Group(note = if (options.routing) null else tr("Сейчас все сайты открываются через VPN.", "All sites open through VPN now.")) {
            Toggle(tr("Использовать маршрутизацию", "Use routing"), tr("Часть сайтов пойдёт напрямую или будет закрыта", "Some sites go directly or get blocked"), options.routing) { model.change { copy(routing = it) } }
        }
        Group(tr("Профили", "Profiles")) {
            options.allProfiles.forEachIndexed { index, profile ->
                if (index > 0) Hairline()
                val detail = when (profile.id) {
                    RoutingProfile.RUSSIA -> tr("Яндекс, ВКонтакте, банки и адреса .ru напрямую", "Yandex, VK, banks and .ru sites go directly")
                    RoutingProfile.ADS -> tr("Рекламные адреса закрыты, остальное через VPN", "Ad addresses blocked, the rest through VPN")
                    else -> summary(profile)
                }
                Choice(nameOf(profile), detail, options.routing && options.profileId == profile.id, extra = {
                    if (!profile.isBuiltIn) Box(
                        Modifier.press { edit(profile) }.semantics { contentDescription = tr("Изменить", "Edit") }.size(44.dp), contentAlignment = Alignment.Center,
                    ) { Glyph(Icon.Edit, ink.ink3, 19.dp) }
                }) { model.change { copy(routing = true, profileId = profile.id) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Chip(tr("Новый", "New"), Icon.Plus, Modifier.weight(1f)) { edit(RoutingProfile.fresh()) }
            Chip(tr("Импорт", "Import"), Icon.Import, Modifier.weight(1f)) {
                sheet.show {
                    Words(tr("Добавить профиль", "Add a profile"), display(19, ink.ink))
                    Column {
                        Item(tr("Из буфера обмена", "From clipboard"), Icon.Copy, detail = tr("Ссылка или текст профиля", "A profile link or text")) {
                            sheet.close()
                            val text = context.pasted()
                            if (RoutingProfile.import(text) == null) problem = tr("В буфере нет профиля маршрутизации.", "There is no routing profile in the clipboard.") else { problem = null; accept(text) }
                        }
                        Hairline()
                        Item(tr("По QR-коду", "By QR code"), Icon.Qr, detail = tr("Камерой или с картинки", "With the camera or from a picture")) { sheet.close(); scan() }
                    }
                }
            }
        }
        problem?.let { Words(it, text(14, ink.danger), Modifier.padding(horizontal = 6.dp)) }
    }
}

private fun summary(profile: RoutingProfile): String {
    val parts = listOfNotNull(
        profile.direct.size.takeIf { it > 0 }?.let { "${tr("напрямую", "direct")} $it" },
        profile.proxy.size.takeIf { it > 0 }?.let { "${tr("через VPN", "through VPN")} $it" },
        profile.block.size.takeIf { it > 0 }?.let { "${tr("закрыто", "blocked")} $it" },
        if (profile.restDirect) tr("остальное напрямую", "the rest direct") else tr("остальное через VPN", "the rest through VPN"),
    )
    return parts.joinToString(", ").replaceFirstChar(Char::uppercase)
}

@Composable
internal fun ProfilePage(model: AppModel, edges: Edges, back: () -> Unit) {
    // Страницу могли восстановить после выгрузки приложения, когда черновика уже нет.
    val start = remember { model.draft ?: RoutingProfile.fresh() }
    val context = LocalContext.current
    val sheet = LocalSheet.current
    val focus = LocalFocusManager.current
    var name by rememberSaveable { mutableStateOf(start.name) }
    var restDirect by rememberSaveable { mutableStateOf(start.restDirect) }
    var direct by rememberSaveable { mutableStateOf(start.direct.joinToString("\n")) }
    var proxy by rememberSaveable { mutableStateOf(start.proxy.joinToString("\n")) }
    var block by rememberSaveable { mutableStateOf(start.block.joinToString("\n")) }
    var problem by remember { mutableStateOf<String?>(null) }
    val known = model.options.profiles.any { it.id == start.id }

    /** Собирает профиль из полей или объясняет, какая строка непонятна. */
    fun build(): RoutingProfile? {
        problem = null
        val geo = GeoData("", DealVpnService.knownGeo(context))
        fun list(text: String): List<String>? = text.split('\n', ',', ' ').map(String::trim).filter(String::isNotEmpty).map { raw ->
            val clean = Address.clean(raw)
            if (clean == null) { problem = tr("Непонятный адрес: $raw", "Unknown address: $raw"); return null }
            if (clean.startsWith("geo") && !geo.has(clean)) { problem = tr("Такого списка нет: $clean", "No such list: $clean"); return null }
            clean
        }.distinct()
        return start.copy(
            name = name.trim().ifEmpty { tr("Мой профиль", "My profile") }, restDirect = restDirect,
            direct = list(direct) ?: return null, proxy = list(proxy) ?: return null, block = list(block) ?: return null,
        )
    }

    SubPage(if (known) tr("Профиль", "Profile") else tr("Новый профиль", "New profile"), edges, back, {
        RoundButton(Icon.Share, tr("Поделиться", "Share")) {
            focus.clearFocus()
            val link = build()?.toLink() ?: return@RoundButton
            sheet.show { ShareProfile(link) }
        }
    }) {
        Group(tr("Название", "Name")) { Input(name, tr("Мой профиль", "My profile"), Modifier.padding(vertical = 10.dp), address = false) { name = it.take(60) } }
        Group(tr("Все остальные сайты", "All other sites")) {
            Segments(listOf(false to tr("Через VPN", "Through VPN"), true to tr("Напрямую", "Direct")), restDirect, Modifier.padding(vertical = 12.dp)) { restDirect = it }
        }
        Group(tr("Напрямую, без VPN", "Direct, without VPN")) { Input(direct, "vk.com\ngeosite:category-ru\n192.168.1.0/24", Modifier.padding(vertical = 10.dp), many = true) { direct = it } }
        Group(tr("Через VPN", "Through VPN")) { Input(proxy, "youtube.com\ngeosite:telegram", Modifier.padding(vertical = 10.dp), many = true) { proxy = it } }
        Group(tr("Закрыть", "Block"), tr("Каждый адрес с новой строки.", "One address per line.")) { Input(block, "geosite:category-ads-all", Modifier.padding(vertical = 10.dp), many = true) { block = it } }
        problem?.let { Words(it, text(14, ink.danger), Modifier.padding(horizontal = 6.dp)) }
        Wide(tr("Сохранить", "Save"), main = true) { focus.clearFocus(); build()?.let { model.saveProfile(it); back() } }
        if (known) Wide(tr("Удалить профиль", "Delete profile"), danger = true) {
            sheet.ask(tr("Удалить профиль?", "Delete profile?"), nameOf(start), tr("Удалить", "Delete")) { model.removeProfile(start.id); back() }
        }
    }
}

@Composable
private fun ShareProfile(link: String) {
    val context = LocalContext.current
    val code by produceState<com.google.zxing.common.BitMatrix?>(null, link) { value = withContext(Dispatchers.Default) { Qr.make(link) } }
    var copied by remember { mutableStateOf(false) }
    Words(tr("Поделиться профилем", "Share profile"), display(19, ink.ink))
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        code?.let { QrPicture(it, tr("QR-код профиля", "Profile QR code"), Modifier.fillMaxWidth(0.72f)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Wide(if (copied) tr("Скопировано", "Copied") else tr("Копировать", "Copy"), Modifier.weight(1f), if (copied) Icon.Check else Icon.Copy) { context.copy(link); copied = true }
        Wide(tr("Отправить", "Send"), Modifier.weight(1f), Icon.Share, main = true) { context.share(link) }
    }
}

// MARK: приложения

private class AppItem(val id: String, val name: String)

private object AppIcons {
    private val ready = LruCache<String, ImageBitmap>(160)
    fun cached(id: String): ImageBitmap? = ready[id]

    fun load(context: Context, id: String): ImageBitmap? = ready[id] ?: runCatching {
        val picture = context.packageManager.getApplicationIcon(id)
        val side = (40 * context.resources.displayMetrics.density).toInt()
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        picture.setBounds(0, 0, side, side)
        picture.draw(Canvas(bitmap))
        bitmap.asImageBitmap().also { ready.put(id, it) }
    }.getOrNull()
}

/** Приложения, которые есть в меню телефона. Полный список установленного мы не запрашиваем. */
private fun installed(context: Context): List<AppItem> {
    val manager = context.packageManager
    val menu = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return manager.queryIntentActivities(menu, 0).map { it.activityInfo }.distinctBy { it.packageName }.filter { it.packageName != context.packageName }
        .map { AppItem(it.packageName, it.applicationInfo.loadLabel(manager).toString()) }.sortedBy { it.name.lowercase() }
}

@Composable
internal fun AppsPage(model: AppModel, edges: Edges, back: (() -> Unit)?) {
    val context = LocalContext.current
    // Правим черновик и сохраняем при выходе: иначе VPN переподключался бы после каждого касания.
    var mode by remember { mutableStateOf(model.options.appsMode) }
    var chosen by remember { mutableStateOf(model.options.apps) }
    val save by rememberUpdatedState { model.change { copy(appsMode = mode, apps = chosen) } }
    DisposableEffect(Unit) { onDispose { save() } }
    var search by rememberSaveable { mutableStateOf("") }
    val all by produceState<List<AppItem>?>(null) { value = withContext(Dispatchers.IO) { installed(context) } }
    // Отмеченные при открытии стоят сверху и не прыгают, пока их переключают.
    val first = remember { model.options.apps }
    SubPage(tr("Приложения", "Apps"), edges, back, scroll = false) {
        Segments(listOf(AppsMode.All to tr("Все", "All"), AppsMode.Only to tr("Только эти", "Only these"), AppsMode.Except to tr("Кроме этих", "Except these")), mode) { mode = it }
        Words(when (mode) {
            AppsMode.All -> tr("Весь телефон работает через VPN.", "The whole phone uses VPN.")
            AppsMode.Only -> tr("Через VPN идут только отмеченные приложения.", "Only the checked apps use VPN.")
            AppsMode.Except -> tr("Отмеченные приложения идут мимо VPN.", "The checked apps bypass VPN.")
        }, text(14, ink.ink2, FontWeight.Medium), Modifier.padding(horizontal = 6.dp))
        if (mode == AppsMode.All) return@SubPage
        Input(search, tr("Найти приложение", "Find an app"), address = false, icon = Icon.Search) { search = it }
        val list = remember(all, search) {
            all?.filter { search.isBlank() || it.name.contains(search.trim(), ignoreCase = true) || it.id.contains(search.trim(), ignoreCase = true) }?.sortedByDescending { it.id in first }
        }
        if (list != null && list.isEmpty()) Words(tr("Ничего не нашлось", "Nothing found"), text(14, ink.ink3, FontWeight.Medium), Modifier.padding(horizontal = 6.dp))
        else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = edges.bottom + 20.dp)) {
            items(list.orEmpty(), key = { it.id }) { app -> AppRow(app, app.id in chosen) { on -> chosen = if (on) chosen + app.id else chosen - app.id } }
        }
    }
}

@Composable
private fun AppRow(app: AppItem, on: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val icon by produceState(AppIcons.cached(app.id), app.id) { if (value == null) value = withContext(Dispatchers.IO) { AppIcons.load(context, app.id) } }
    Row(
        Modifier.fillMaxWidth().toggleable(on, null, null, true, Role.Checkbox, onChange).heightIn(min = 58.dp).padding(horizontal = 6.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val picture = icon
        if (picture != null) Image(picture, null, Modifier.size(40.dp)) else Spacer(Modifier.size(40.dp).background(ink.chip, RoundedCornerShape(12.dp)))
        Words(app.name, text(16, ink.ink), Modifier.weight(1f), lines = 1)
        Mark(on)
    }
}

// MARK: журналы

@Composable
internal fun LogsPage(model: AppModel, edges: Edges, back: (() -> Unit)?) {
    val options = model.options
    val context = LocalContext.current
    var journal by rememberSaveable { mutableStateOf(Journal.Connection) }
    var turn by remember { mutableStateOf(0) }
    val owner = LocalLifecycleOwner.current
    val lines by produceState(emptyList<String>(), journal, turn) { owner.whileShown { while (true) { value = withContext(Dispatchers.IO) { journal.tail(context) }; delay(2000) } } }
    val sheet = LocalSheet.current
    SubPage(tr("Журналы", "Logs"), edges, back, {
        if (lines.isNotEmpty()) RoundButton(Icon.Share, tr("Отправить", "Send")) { context.share(lines.asReversed().joinToString("\n").takeLast(90_000)) }
        RoundButton(Icon.Sliders, tr("Что записывать", "What to record")) { sheet.show { LogSettings(model) } }
    }, scroll = false) {
        Segments(listOf(
            Journal.Connection to tr("Связь", "Link"), Journal.Tunnel to tr("Туннель", "Tunnel"), Journal.Access to tr("Доступ", "Access"), Journal.Subscription to tr("Подписка", "Sub"),
        ), journal) { journal = it }
        if (lines.isEmpty()) Words(when {
            options.logLevel == LogLevel.None -> tr("Журналы выключены.", "Logs are off.")
            journal == Journal.Access && !options.logAccess -> tr("Адреса сайтов не записываются. Это можно включить в настройках журнала.", "Site addresses are not recorded. You can turn this on in log settings.")
            else -> tr("Пока пусто", "Nothing yet")
        }, text(14, ink.ink3, FontWeight.Medium), Modifier.padding(horizontal = 6.dp))
        else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth().card().padding(horizontal = 14.dp), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(lines) { Words(it, text(12, ink.ink2, FontWeight.Medium).copy(fontFamily = FontFamily.Monospace)) }
            }
            Wide(tr("Очистить", "Clear"), Modifier.padding(bottom = edges.bottom + 14.dp), Icon.Trash) { journal.clear(context); turn++ }
        }
    }
}

@Composable
private fun LogSettings(model: AppModel) {
    val options = model.options
    Words(tr("Что записывать", "What to record"), display(19, ink.ink))
    Column {
        LogLevel.entries.forEachIndexed { index, level ->
            if (index > 0) Hairline()
            Choice(if (level == LogLevel.None) tr("Ничего", "Nothing") else level.name, when (level) {
                LogLevel.None -> null
                LogLevel.Error -> tr("Только ошибки", "Errors only")
                LogLevel.Warning -> tr("Ошибки и предупреждения", "Errors and warnings")
                LogLevel.Info -> tr("Подробно", "Detailed")
                LogLevel.Debug -> tr("Всё, для поиска неполадок", "Everything, for troubleshooting")
            }, options.logLevel == level) { model.change { copy(logLevel = level) } }
        }
        Hairline()
        Toggle(tr("Адреса сайтов", "Site addresses"), tr("Журнал остаётся на телефоне", "The log stays on the phone"), options.logAccess, options.logLevel != LogLevel.None) { model.change { copy(logAccess = it) } }
    }
}
