package com.dealands.connect.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dealands.connect.model.AppModel
import com.dealands.connect.model.Subscription
import com.dealands.connect.model.tr
import com.dealands.connect.vpn.Speed
import com.dealands.connect.vpn.TunnelPhase
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(model: AppModel, edges: Edges, openServers: () -> Unit) {
    val expired = model.servers.isEmpty() || model.subscription?.isExpired() == true
    val phase = model.phase
    val pose = when {
        expired -> Pose.Expired
        phase == TunnelPhase.Connecting -> Pose.Loading
        phase.isOn -> Pose.Flight
        else -> Pose.Sleep
    }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(phase.isOn) { if (phase.isOn) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    OrbitPage(
        edges,
        orbit = { Orbit(pose, model.servers, model.selected?.id, termProgress(model.subscription), phase, onSelect = model::select) },
        status = { Status(model, expired) },
        controls = {
            Column(verticalArrangement = Arrangement.spacedBy(if (LocalCompact.current) 8.dp else Gap)) {
                if (!expired) ServerButton(model, openServers)
                MainButton(model, expired)
            }
        },
    )
}

/** Полное кольцо — 30 дней, у длинных подписок шкала больше, как в кабинете. */
internal fun termProgress(subscription: Subscription?, now: Long = System.currentTimeMillis()): Float {
    val expires = subscription?.expires ?: return 1f
    val days = ((expires - now) / Subscription.DAY).coerceAtLeast(0.0)
    val scale = listOf(30.0, 90.0, 180.0, 365.0).firstOrNull { days <= it } ?: days
    return (days / scale).toFloat()
}

@Composable
private fun Status(model: AppModel, expired: Boolean) {
    val p = ink
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (LocalCompact.current) 0.dp else 6.dp)) {
        AnimatedContent(
            if (expired) null else model.phase, Modifier.fillMaxWidth(), contentAlignment = Alignment.Center, label = "status",
            transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) },
        ) { phase ->
            Box(Modifier.fillMaxWidth().heightIn(min = if (LocalCompact.current) 38.dp else 50.dp), contentAlignment = Alignment.Center) {
                when (phase) {
                    null -> FitWords(tr("Подписка закончилась", "Subscription ended"), display(23, p.ink), center = true)
                    TunnelPhase.Off -> FitWords(tr("Не подключено", "Not connected"), display(26, p.ink), center = true)
                    TunnelPhase.Connecting -> FitWords(tr("Подключаемся", "Connecting"), display(26, p.ink), center = true)
                    TunnelPhase.Stopping -> FitWords(tr("Отключаемся", "Disconnecting"), display(26, p.ink), center = true)
                    is TunnelPhase.On -> FitWords(tr("Подключено", "Connected"), display(26, p.ink), center = true)
                }
            }
        }
        // Место под две строки занято всегда, поэтому орбита не прыгает при смене текста. На низком экране его нет.
        val lines = if (LocalCompact.current) 1 else 2
        val room = with(LocalDensity.current) { (15 * 1.32f * lines * fontScale).dp }
        Box(Modifier.fillMaxWidth().heightIn(min = room), contentAlignment = Alignment.TopCenter) {
            val problem = model.problem
            val phase = model.phase
            val expires = model.subscription?.expires
            when {
                problem != null -> Words(problem, text(15, p.danger), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, center = true)
                phase is TunnelPhase.On && !expired -> Session(phase.since, if (model.options.statistics) model.speed else null)
                expired -> Words(tr("Продлите её в личном кабинете", "Renew it in your account"), text(15, p.ink2), center = true)
                expires != null -> Words("${tr("Подписка до", "Valid until")} ${Format.date(expires)}", text(15, p.ink2), center = true)
            }
        }
    }
}

/** Время подключения и скорость одной спокойной строкой. Если не помещается, скорость переходит ниже. */
@Composable
private fun Session(since: Long, speed: Speed?) {
    if (speed == null) return SessionClock(since)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(2.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        SessionClock(since)
        Rates(speed)
    }
}

@Composable
private fun Rates(speed: Speed) = Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    Rate(Icon.Down, speed.down, tr("Загрузка", "Download"))
    Rate(Icon.Up, speed.up, tr("Отдача", "Upload"))
}

@Composable
private fun Rate(icon: Icon, value: Long, name: String) {
    val label = Format.speed(value)
    Row(
        Modifier.clearAndSetSemantics { contentDescription = "$name $label" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Glyph(icon, ink.orbit, 15.dp, 3f)
        Words(label, text(15, ink.ink2).copy(fontFeatureSettings = "tnum"), lines = 1)
    }
}

@Composable
private fun SessionClock(since: Long) {
    val owner = LocalLifecycleOwner.current
    var seconds by remember(since) { mutableLongStateOf(((SystemClock.elapsedRealtime() - since) / 1000).coerceAtLeast(0)) }
    LaunchedEffect(since) {
        owner.whileShown {
            while (true) {
                val passed = (SystemClock.elapsedRealtime() - since).coerceAtLeast(0)
                seconds = passed / 1000
                delay(1000 - passed % 1000 + 5)
            }
        }
    }
    // Экранный диктор не должен читать каждую секунду. Цифры одной ширины, поэтому строка не дрожит.
    Words(Format.clock(seconds), text(16, ink.ink).copy(fontFeatureSettings = "tnum"), Modifier.clearAndSetSemantics {}, lines = 1)
}

@Composable
private fun ServerButton(model: AppModel, open: () -> Unit) {
    val server = model.selected ?: return
    Row(
        Modifier.fillMaxWidth().press(label = tr("Открыть список серверов", "Open the server list"), onClick = open).glass().heightIn(min = if (LocalCompact.current) 56.dp else 62.dp).padding(start = 12.dp, end = 20.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        FlagCircle(server, 40.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            FitWords(server.title, text(17, ink.ink), least = 0.76f)
            server.detail?.let { Words(it, text(13, ink.ink2, FontWeight.Medium), lines = 1) }
        }
        PingLabel(model.pings[server.id])
        Glyph(Icon.Forward, ink.ink3, 17.dp, 2.8f)
    }
}

@Composable
private fun MainButton(model: AppModel, expired: Boolean) {
    val phase = model.phase
    val active = phase.isActive && !expired
    val links = LocalUriHandler.current
    val haptic = LocalHapticFeedback.current
    val title = when {
        expired -> tr("Продлить", "Renew")
        phase.isOn -> tr("Отключиться", "Disconnect")
        phase == TunnelPhase.Connecting -> tr("Отменить", "Cancel")
        else -> tr("Подключиться", "Connect")
    }
    val base = Modifier.fillMaxWidth().press(enabled = expired || phase != TunnelPhase.Stopping) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (expired) links.open(Links.CABINET) else model.toggle()
    }
    val color = if (active) ink.ink else Color.White
    Row(
        (if (active) base.glass() else base.helmet()).heightIn(min = if (LocalCompact.current) 50.dp else 54.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        Glyph(if (expired) Icon.Outside else Icon.Power, color, 20.dp, 2.8f)
        FitWords(title, display(16, color), Modifier.weight(1f, fill = false))
    }
}
