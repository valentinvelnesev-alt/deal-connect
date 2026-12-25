package com.dealands.connect.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dealands.connect.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import com.dealands.connect.model.Ping
import com.dealands.connect.model.tr

@Composable
fun Words(text: String, style: TextStyle, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE, center: Boolean = false) =
    BasicText(text, modifier, if (center) style.copy(textAlign = TextAlign.Center) else style, maxLines = lines, overflow = TextOverflow.Ellipsis)

/** Строка, которая уменьшает буквы, если не помещается по ширине. */
@Composable
fun FitWords(text: String, style: TextStyle, modifier: Modifier = Modifier, center: Boolean = false, least: Float = 0.55f) =
    BasicText(
        text, modifier, if (center) style.copy(textAlign = TextAlign.Center) else style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = (style.fontSize.value * least).sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
    )

/** Нажатие без ряби: элемент чуть уменьшается под пальцем. */
fun Modifier.press(enabled: Boolean = true, role: Role? = Role.Button, label: String? = null, onClick: () -> Unit): Modifier = composed {
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) 0.97f else 1f, spring(dampingRatio = 0.6f, stiffness = 900f), label = "press")
    graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(touch, indication = null, enabled = enabled, role = role, onClickLabel = label, onClick = onClick)
}

val Pill = RoundedCornerShape(percent = 50)
val CardShape = RoundedCornerShape(28.dp)

@Composable
fun Modifier.glass(shape: androidx.compose.ui.graphics.Shape = Pill): Modifier {
    val p = ink
    return background(Brush.verticalGradient(listOf(p.glassTop, p.glassLow)), shape).border(1.dp, rim(), shape)
}

/** Синяя кнопка с бликом по краю. */
fun Modifier.helmet(shape: androidx.compose.ui.graphics.Shape = Pill): Modifier = background(Helmet.brush, shape).border(1.dp, Shine, shape)

private val Shine = Brush.verticalGradient(0f to Color(0x80FFFFFF), 0.5f to Color(0x14FFFFFF), 1f to Color(0x2EFFFFFF))

/** Плотная карточка: закрывает маскота, который выглядывает из-за её края. */
@Composable
fun Modifier.card(): Modifier {
    val p = ink
    return shadow(if (p.dark) 0.dp else 10.dp, CardShape, ambientColor = Color(0x33203A70), spotColor = Color(0x33203A70))
        .background(p.card, CardShape)
        .border(1.dp, p.hairline, CardShape)
}

@Composable
fun Hairline(modifier: Modifier = Modifier) = Spacer(modifier.fillMaxWidth().height(1.dp).background(ink.hairline))

@Composable
fun Brand(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val logo = androidx.compose.ui.graphics.ImageBitmap.imageResource(R.drawable.logo)
        androidx.compose.foundation.Image(logo, null, Modifier.size(38.dp).graphicsLayer { shape = RoundedCornerShape(11.dp); clip = true })
        FitWords("Deal Connect", display(16, ink.ink), Modifier.weight(1f, fill = false))
    }
}

/** Кнопка второго плана. */
@Composable
fun Chip(title: String, icon: Icon?, modifier: Modifier = Modifier, color: Color = ink.ink, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        modifier.press(enabled, onClick = onClick).glass().heightIn(min = 46.dp).padding(horizontal = 17.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Glyph(icon, color, 19.dp)
        FitWords(title, text(15, color))
    }
}

@Composable
fun PingLabel(ping: Ping?) {
    val p = ink
    when (ping) {
        is Ping.Time -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Spacer(Modifier.size(7.dp).background(if (ping.ms < 80) p.mint else if (ping.ms < 180) p.amber else p.danger, CircleShape))
            Words("${ping.ms} ${tr("мс", "ms")}", text(15, p.ink2).copy(fontFeatureSettings = "tnum"), lines = 1)
        }
        Ping.Measuring -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(3) { Spacer(Modifier.size(5.dp).background(p.ink3.copy(alpha = 0.35f + it * 0.2f), CircleShape)) }
        }
        Ping.None -> Words("—", text(15, p.ink3), lines = 1)
        null -> Unit
    }
}

@Composable
fun Switch(on: Boolean) {
    val shift by animateDpAsState(if (on) 22.dp else 0.dp, spring(dampingRatio = 0.75f, stiffness = 700f), label = "switch")
    val p = ink
    Box(Modifier.size(54.dp, 32.dp).background(if (on) Helmet.brush else Brush.verticalGradient(listOf(p.ink3.copy(alpha = 0.35f), p.ink3.copy(alpha = 0.35f))), Pill).padding(4.dp)) {
        Spacer(Modifier.offset { androidx.compose.ui.unit.IntOffset(shift.roundToPx(), 0) }.size(24.dp).background(Color.White, CircleShape))
    }
}

/** Круглая кнопка со значком. */
@Composable
fun RoundButton(icon: Icon, label: String, modifier: Modifier = Modifier, color: Color = ink.ink, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.press(enabled, label = label, onClick = onClick).semantics { contentDescription = label }.size(46.dp).glass(CircleShape),
        contentAlignment = Alignment.Center,
    ) { Glyph(icon, color, 21.dp) }
}

/**
 * Обновление подписки. Размер кнопки не меняется: крутится только стрелка, а после ответа на миг появляется галочка.
 * Оборот всегда доходит до конца, поэтому движение не обрывается на полпути.
 */
@Composable
fun RefreshButton(loading: Boolean, done: Int, onClick: () -> Unit) {
    val turn = remember { Animatable(0f) }
    var tick by remember { mutableStateOf(false) }
    var seen by remember { mutableIntStateOf(done) }
    val busy by rememberUpdatedState(loading)
    // Один эффект на всю жизнь кнопки: ответ не обрывает оборот, а уход со страницы останавливает всё сразу.
    LaunchedEffect(Unit) {
        while (true) {
            snapshotFlow { busy }.first { it }
            do { turn.animateTo(360f, tween(850, easing = LinearEasing)); turn.snapTo(0f) } while (busy)
        }
    }
    LaunchedEffect(done) {
        if (done == seen) return@LaunchedEffect
        seen = done
        delay(500)
        tick = true
        delay(1400)
        tick = false
    }
    val label = tr("Обновить подписку", "Refresh subscription")
    Box(
        Modifier.press(!loading, label = label, onClick = onClick).semantics { contentDescription = label }.size(46.dp).glass(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(tick, animationSpec = tween(220), label = "refresh") {
            Glyph(if (it) Icon.Check else Icon.Refresh, if (it) ink.mint else ink.ink, 21.dp, modifier = Modifier.graphicsLayer { rotationZ = if (it) 0f else turn.value })
        }
    }
}

/** Заголовок раздела: маскот выглядывает из-за верхнего края карточки, ноги закрыты. */
@Composable
fun PeekHeader(title: String, pose: Pose, lead: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f).padding(start = 6.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            FitWords(title, display(28, ink.ink), Modifier.semantics { heading() })
            lead()
        }
        // Высота меньше самой картинки: нижняя часть уходит под карточку.
        Box(Modifier.size(140.dp, 116.dp)) {
            Mascot(pose, Modifier.align(Alignment.TopCenter).wrapContentSize(Alignment.TopCenter, unbounded = true).size(172.dp))
        }
    }
}

/** Фон кабинета: мягкое сияние шлема справа сверху, в тёмной теме ещё и звёзды. */
@Composable
fun Backdrop(modifier: Modifier = Modifier) {
    val dark = ink.dark
    val base = ink.base
    Spacer(modifier.fillMaxSize().drawWithCache {
        val w = size.width
        val h = size.height
        val glows = if (dark) listOf(Brush.radialGradient(listOf(Color(0xFF232B40), Color(0x00232B40)), Offset(w * 0.75f, 0f), h * 0.62f))
        else listOf(
            Brush.linearGradient(listOf(Color(0xFFF7F9FE), Color(0xFFE6ECF8)), Offset.Zero, Offset(w, h)),
            Brush.radialGradient(listOf(Color(0xFFC4D5FB), Color(0x00C4D5FB)), Offset(w * 0.88f, 0f), maxOf(w, h * 0.5f)),
            Brush.radialGradient(listOf(Color(0xFFDCD9FA), Color(0x00DCD9FA)), Offset(0f, h), maxOf(w, h * 0.5f) * 0.9f),
        )
        onDrawBehind {
            drawRect(base)
            glows.forEach { drawRect(it) }
            if (dark) for ((x, y, r, a) in stars) drawCircle(Color.White, r * density / 2, Offset(x * w, y * h), alpha = a)
        }
    })
}

private class Star(private val x: Float, private val y: Float, private val r: Float, private val a: Float) {
    operator fun component1() = x
    operator fun component2() = y
    operator fun component3() = r
    operator fun component4() = a
}

private val stars = listOf(
    Star(0.12f, 0.18f, 1.6f, 0.8f), Star(0.72f, 0.12f, 2.2f, 0.7f), Star(0.42f, 0.66f, 1.5f, 0.6f), Star(0.88f, 0.78f, 1.6f, 0.6f),
    Star(0.24f, 0.88f, 1.5f, 0.6f), Star(0.58f, 0.09f, 1.4f, 0.6f), Star(0.06f, 0.52f, 1.7f, 0.6f), Star(0.94f, 0.34f, 1.6f, 0.7f),
    Star(0.34f, 0.08f, 1.5f, 0.6f), Star(0.64f, 0.92f, 1.5f, 0.6f), Star(0.80f, 0.56f, 1.5f, 0.5f), Star(0.05f, 0.30f, 2.0f, 0.5f),
    Star(0.50f, 0.75f, 1.3f, 0.4f), Star(0.97f, 0.62f, 1.4f, 0.5f), Star(0.17f, 0.70f, 1.3f, 0.5f),
)
