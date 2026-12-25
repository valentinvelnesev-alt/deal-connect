package com.dealands.connect.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature
import com.dealands.connect.model.AppModel
import com.dealands.connect.model.RoutingProfile
import com.dealands.connect.model.tr
import kotlinx.coroutines.delay

enum class Page(private val russian: String, private val english: String, val icon: Icon) {
    Home("Главная", "Home", Icon.Planet), Servers("Серверы", "Servers", Icon.Servers), Settings("Настройки", "Settings", Icon.Sliders);

    val title get() = tr(russian, english)
}

/** Страницы внутри настроек. */
enum class Spot { Subscription, Routing, Profile, Apps, Ping, Look, Notifications, Other, Stats, Logs, Agent, About }

@Composable
fun Root(model: AppModel) {
    var page by rememberSaveable { mutableStateOf(Page.entries.firstOrNull { it.name == model.firstPage } ?: if (Spot.entries.any { it.name == model.firstPage }) Page.Settings else Page.Home) }
    // Путь внутри настроек: с каждой страницы можно вернуться на шаг назад.
    var trail by rememberSaveable { mutableStateOf(ArrayList(listOfNotNull(Spot.entries.firstOrNull { it.name == model.firstPage }))) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    val sheet = remember { SheetHost() }
    val scene = rememberScene(LocalContext.current)
    val fold = foldingFeature()

    fun open(spot: Spot) { trail = ArrayList(trail + spot) }
    fun back() { trail = ArrayList(trail.dropLast(1)) }
    fun review(profile: RoutingProfile) {
        model.draft = profile
        page = Page.Settings
        trail = arrayListOf(Spot.Routing, Spot.Profile)
    }
    /** Из буфера, с камеры или с картинки может прийти и подписка, и профиль маршрутизации. */
    fun accept(text: String) {
        val profile = RoutingProfile.import(text)
        if (profile != null && model.subscription != null) review(profile) else model.add(text)
    }

    LaunchedEffect(model.incoming) {
        val profile = model.incoming ?: return@LaunchedEffect
        model.incoming = null
        if (model.subscription != null) review(profile)
    }

    // Подписку удалили: новая начнётся с главного экрана, а не со страницы, с которой ушли.
    val ready = model.subscription != null
    LaunchedEffect(ready) { if (!ready) { delay(400); page = Page.Home; trail = arrayListOf() } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 640.dp
        val safe = WindowInsets.safeDrawing.asPaddingValues()
        val side = LocalLayoutDirection.current
        val left = safe.calculateStartPadding(side)
        val right = safe.calculateEndPadding(side)
        val top = safe.calculateTopPadding()
        val bottom = safe.calculateBottomPadding()

        val density = LocalDensity.current
        val hinge = fold?.bounds
        val upright = fold?.orientation == FoldingFeature.Orientation.VERTICAL
        val table = if (hinge != null && !upright && fold.state == FoldingFeature.State.HALF_OPENED) with(density) { hinge.top.toDp() } else null
        // Телефон лежит на боку: панель разделов уходит влево, чтобы не съедать высоту.
        val rail = maxHeight < 480.dp && maxWidth > 560.dp && !upright
        val book = when {
            table != null || rail -> null
            hinge != null && upright && maxWidth >= 560.dp -> with(density) { hinge.centerX().toDp() } - left
            maxWidth >= 600.dp && maxWidth > maxHeight * 0.7f -> maxWidth / 2 - left
            else -> null
        }

        CompositionLocalProvider(LocalCompact provides compact, LocalFrame provides Frame(book, table), LocalSheet provides sheet) {
            val inside = page == Page.Settings && trail.isNotEmpty()
            // На внутренней странице панель разделов прячется: место нужнее настройкам.
            val bar = ready && !rail && (!inside || book != null)
            val under = bottom + if (compact) 4.dp else 10.dp
            BackHandler(ready && (page != Page.Home || inside)) { if (inside) back() else page = Page.Home }
            // Всё, что видно сквозь стеклянную панель, рисуется в одном слое под ней.
            Box(Modifier.fillMaxSize().record(scene)) {
                Backdrop()
                Crossfade(ready, animationSpec = tween(400), label = "entry") { entered ->
                    if (!entered) {
                        Box(Modifier.padding(start = left, end = right)) { WelcomeScreen(model, Edges(top, bottom)) { scanning = true } }
                        return@Crossfade
                    }
                    Box(Modifier.fillMaxSize().padding(start = left, end = right)) {
                        val edges = if (rail) Edges(top, bottom) else Edges(top, under + BarHeight + if (compact) 8.dp else Gap, bottom)
                        val here = Place(page, if (page == Page.Settings && book == null) trail.lastOrNull() else null, trail.size)
                        AnimatedContent(here, Modifier.padding(start = if (rail) 92.dp else 0.dp), label = "page", contentKey = { it.page to it.spot }, transitionSpec = { turn(initialState, targetState) }) { place ->
                            when {
                                place.page == Page.Home -> HomeScreen(model, edges) { page = Page.Servers }
                                place.page == Page.Servers -> ServersScreen(model, edges) { page = Page.Home }
                                place.spot != null -> SpotPage(model, place.spot, Edges(top, bottom), ::back, ::open, ::accept) { scanning = true }
                                book != null -> Row(Modifier.fillMaxSize()) {
                                    Box(Modifier.width(book)) { SettingsScreen(model, Edges(top, bottom), trail.firstOrNull() ?: Spot.Subscription) { trail = arrayListOf(it) } }
                                    val detail = Place(Page.Settings, trail.lastOrNull() ?: Spot.Subscription, trail.size)
                                    AnimatedContent(detail, Modifier.weight(1f), label = "detail", contentKey = { it.spot }, transitionSpec = { turn(initialState, targetState) }) { shown ->
                                        SpotPage(model, shown.spot!!, edges, if (shown.depth > 1) ::back else null, ::open, ::accept) { scanning = true }
                                    }
                                }
                                else -> SettingsScreen(model, edges, null, ::open)
                            }
                        }
                    }
                }
            }
            fun pick(next: Page) { page = next; trail = arrayListOf() }
            Box(Modifier.fillMaxSize().padding(start = left, end = right)) {
                if (rail && ready) Tabs(scene, page, upright = true, Modifier.align(Alignment.CenterStart).padding(start = 8.dp, top = top, bottom = bottom), ::pick)
                AnimatedVisibility(
                    bar, Modifier.align(Alignment.BottomCenter).padding(start = book ?: 0.dp),
                    enter = slideInVertically(tween(260)) { it } + fadeIn(tween(200)), exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(160)),
                ) { Tabs(scene, page, upright = false, Modifier.padding(start = 20.dp, end = 20.dp, bottom = under), ::pick) }
            }
            UpdateCard(model, top)
            SheetLayer(sheet, Edges(top, bottom))
            AnimatedVisibility(scanning, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
                Scanner(Edges(top, bottom), close = { scanning = false }) { scanning = false; accept(it) }
            }
        }
    }
}

private data class Place(val page: Page, val spot: Spot?, val depth: Int)

/** Вглубь страница приходит справа, назад — слева, между разделами просто проявляется. */
private fun turn(from: Place, to: Place): ContentTransform {
    if (from.page != to.page || from.depth == to.depth) return fadeIn(tween(180)) togetherWith fadeOut(tween(140))
    val way = if (to.depth > from.depth) 1 else -1
    return (slideInHorizontally(tween(260)) { it / 5 * way } + fadeIn(tween(220))) togetherWith (slideOutHorizontally(tween(260)) { -it / 8 * way } + fadeOut(tween(160)))
}
