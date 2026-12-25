package com.dealands.connect.ui

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.dealands.connect.model.Server
import com.dealands.connect.vpn.TunnelPhase
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val LAP = 84_000L
private const val TILT = -25 * PI / 180

/**
 * Орбита из личного кабинета. Внешнее кольцо показывает остаток срока, маскот в центре — состояние VPN,
 * по внутренней орбите летят страны серверов: касание выбирает сервер.
 *
 * Слои независимы. Неподвижный рисунок записывается один раз, движение меняет только слой с флагами
 * и читается при рисовании, поэтому экран не пересобирается. Когда приложение не видно, кадров нет вовсе.
 */
@Composable
fun Orbit(
    pose: Pose, servers: List<Server>, selectedId: String?, progress: Float, phase: TunnelPhase,
    modifier: Modifier = Modifier, onSelect: (Server) -> Unit = {},
) {
    val context = LocalContext.current
    val calm = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val spread = remember { Animatable(if (calm) 1f else 0f) }
    LaunchedEffect(Unit) { spread.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessVeryLow * 0.7f)) }

    Box(modifier, contentAlignment = Alignment.Center) {
        Ground(phase.isOn)
        Term(progress) { spread.value }
        if (phase == TunnelPhase.Connecting && !calm) Comet()
        // Страны пролетают за маскотом и никогда его не закрывают.
        if (servers.isNotEmpty()) Countries(remember(servers, selectedId) { onOrbit(servers, selectedId) }, selectedId, calm, { spread.value }, onSelect)
        LiveMascot(pose, Modifier.fillMaxSize(0.57f))
    }
}

/** Сияние, деления, звёзды и линия орбиты: записываются один раз. */
@Composable
private fun Ground(isOn: Boolean) {
    val p = ink
    val power = (if (isOn) 1f else 0.45f) * (if (p.dark) 1f else 0.55f)
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val side = size.width
        val c = Offset(side / 2, side / 2)
        val glow = Brush.radialGradient(listOf(Color(0xFF3265E2).copy(alpha = 0.42f), Color(0xFF446FE4).copy(alpha = 0.12f), Color(0x00446FE4)), c, side * 0.47f)
        val path = Brush.verticalGradient(listOf(p.orbit.copy(alpha = 0.24f), p.orbit.copy(alpha = 0.48f), p.orbit.copy(alpha = 0.85f)))
        val sparkles = listOf(0.24f to 0.26f, 0.77f to 0.70f).map { (x, y) -> sparkle(Offset(x * side, y * side), side * 0.02f) }
        onDrawBehind {
            drawCircle(glow, side * 0.47f, c, alpha = power)
            for (i in 0 until 60) {
                val major = i % 5 == 0
                val angle = i * PI / 30
                val outer = side * if (major) 0.45f else 0.448f
                val inner = side * if (major) 0.433f else 0.4405f
                val way = Offset(sin(angle).toFloat(), -cos(angle).toFloat())
                drawLine(p.orbit.copy(alpha = if (major) 0.62f else 0.3f), c + way * outer, c + way * inner, (if (major) 1.2f else 0.7f) * density, StrokeCap.Round)
            }
            for (dot in dots) drawCircle(p.orbit, dot[2] * density, Offset(dot[0] * side, dot[1] * side), alpha = 0.55f)
            sparkles.forEach { drawPath(it, p.orbit, alpha = 0.8f) }
            rotate(-25f, c) {
                val box = Size(side * 0.74f, side * 0.58f)
                drawOval(path, Offset(c.x - box.width / 2, c.y - box.height / 2), box, style = Stroke(density))
            }
        }
    })
}

private val dots = listOf(
    floatArrayOf(0.20f, 0.35f, 1.3f), floatArrayOf(0.35f, 0.14f, 0.8f), floatArrayOf(0.68f, 0.20f, 0.8f),
    floatArrayOf(0.57f, 0.86f, 1.3f), floatArrayOf(0.23f, 0.74f, 0.8f), floatArrayOf(0.84f, 0.38f, 0.9f),
)

private fun sparkle(p: Offset, r: Float) = Path().apply {
    moveTo(p.x, p.y - r)
    for ((dx, dy) in listOf(1f to 0f, 0f to 1f, -1f to 0f, 0f to -1f)) quadraticTo(p.x, p.y, p.x + dx * r, p.y + dy * r)
}

/** Внешнее кольцо: остаток срока подписки. */
@Composable
private fun Term(progress: Float, spread: () -> Float) {
    val p = ink
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val side = size.width
        val width = side * 0.0105f
        val line = Brush.linearGradient(listOf(Color(0xFF5068ED), Color(0xFF488CFF), p.orbitEnd), Offset(0f, side / 2), Offset(side, side))
        onDrawBehind {
            drawCircle(p.hairline, side * 0.47f, style = Stroke(width))
            if (progress <= 0f) return@onDrawBehind
            val sweep = 360f * progress * spread().coerceIn(0f, 1f)
            arc(line, -90f, sweep, side, width * 2.6f, 0.16f)
            arc(line, -90f, sweep, side, width, 1f)
            val end = (sweep - 90) * PI / 180
            val tip = center + Offset(cos(end).toFloat(), sin(end).toFloat()) * (side * 0.47f)
            drawCircle(p.orbitEnd, side * 0.0325f, tip, alpha = 0.22f)
            drawCircle(p.orbitEnd, side * 0.017f, tip)
            drawCircle(Color.White, side * 0.017f - 2 * density, tip)
        }
    })
}

private fun DrawScope.arc(brush: Brush, start: Float, sweep: Float, side: Float, width: Float, alpha: Float) =
    drawArc(brush, start, sweep, false, Offset(side * 0.03f, side * 0.03f), Size(side * 0.94f, side * 0.94f), alpha, Stroke(width, cap = StrokeCap.Round))

/** Пока идёт подключение, по внешнему кольцу бежит огонёк. */
@Composable
private fun Comet() {
    var turn by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { while (true) withFrameMillis { turn = it % 1500 / 1500f } }
    val end = ink.orbitEnd
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val tail = Brush.sweepGradient(0f to end.copy(alpha = 0f), 0.02f to end.copy(alpha = 0f), 0.22f to end, 0.25f to end, 0.26f to end.copy(alpha = 0f), 1f to end.copy(alpha = 0f))
        onDrawBehind { rotate(turn * 360 - 90) { arc(tail, 7f, 73f, size.width, size.width * 0.016f, 1f) } }
    })
}

@Composable
private fun Countries(items: List<Server>, selectedId: String?, calm: Boolean, spread: () -> Float, onSelect: (Server) -> Unit) {
    val p = ink
    var time by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    if (!calm) LaunchedEffect(Unit) {
        // Полёт медленный, тридцати кадров в секунду хватает. Между кадрами процессор спит.
        while (true) {
            withFrameMillis { time = it }
            delay(24)
        }
    }
    val choose by rememberUpdatedState(onSelect)
    fun place(index: Int, side: Float): Offset {
        val angle = time % LAP / LAP.toDouble() * 2 * PI - index / items.size.toDouble() * 2 * PI
        val x = 0.37 * cos(angle)
        val y = 0.29 * sin(angle)
        return Offset(((x * cos(TILT) - y * sin(TILT)) * side).toFloat(), ((x * sin(TILT) + y * cos(TILT)) * side).toFloat())
    }
    Spacer(
        Modifier.fillMaxSize()
            .pointerInput(items) {
                detectTapGestures { tap ->
                    val side = min(size.width, size.height).toFloat()
                    val from = tap - Offset(side / 2, side / 2)
                    // Середину занимает маскот: флаг за ним не виден, значит и выбрать его случайно нельзя.
                    if (hypot(from.x, from.y) < side * 0.2f) return@detectTapGestures
                    val near = items.indices.minByOrNull { (place(it, side) - from).getDistance() } ?: return@detectTapGestures
                    if ((place(near, side) - from).getDistance() < maxOf(28.dp.toPx(), side * 0.08f)) choose(items[near])
                }
            }
            .drawWithCache {
                val side = size.width
                val big = (side * 0.115f).roundToInt()
                val small = (side * 0.085f).roundToInt()
                val images = items.map { server -> Flags.image(server, if (server.id == selectedId) big else small) }
                val bolt = androidx.compose.ui.graphics.vector.PathParser().parsePathString(Icon.Bolt.data).toPath()
                onDrawBehind {
                    val open = spread().coerceAtLeast(0f)
                    items.forEachIndexed { index, server ->
                        val at = center + place(index, side) * open
                        val chosen = server.id == selectedId
                        val d = (if (chosen) big else small).toFloat()
                        if (chosen) {
                            drawCircle(Helmet.high, d / 2 + 9 * density, at, alpha = 0.22f)
                            drawCircle(Helmet.high, d / 2 + 4.6f * density, at)
                            drawCircle(p.base, d / 2 + 2 * density, at)
                        }
                        val image = images[index]
                        if (image != null) {
                            drawImage(image, dstOffset = IntOffset((at.x - d / 2).roundToInt(), (at.y - d / 2).roundToInt()), dstSize = IntSize(d.toInt(), d.toInt()), filterQuality = FilterQuality.Low)
                        } else {
                            drawCircle(Helmet.base, d / 2, at)
                            translate(at.x - d / 4, at.y - d / 4) {
                                drawContext.transform.scale(d / 48, d / 48, Offset.Zero)
                                drawPath(bolt, Color.White)
                            }
                        }
                        drawCircle(p.ink, d / 2, at, alpha = 0.14f, style = Stroke(0.7f * density))
                    }
                }
            },
    )
}

/** По одному серверу на страну, не больше семи; выбранный есть всегда. */
internal fun onOrbit(servers: List<Server>, selectedId: String?): List<Server> {
    val selected = servers.firstOrNull { it.id == selectedId }
    val seen = mutableSetOf<String>()
    selected?.country?.let(seen::add)
    val unique = servers.filter { it.id == selectedId || seen.add(it.country ?: it.id) }
    if (unique.size <= 7) return unique
    val head = unique.take(7)
    return if (selected == null || selected in head) head else head.dropLast(1) + selected
}
