package com.dealands.connect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Наибольший квадрат, который помещается в отведённое место. */
@Composable
private fun Whole(orbit: @Composable () -> Unit) = BoxWithConstraints(contentAlignment = Alignment.Center) {
    Box(Modifier.size(minOf(maxWidth, maxHeight, 640.dp)), propagateMinConstraints = true) { orbit() }
}

/**
 * Экран с орбитой: она занимает всё место, которое осталось от текста и кнопок. На маленьком экране или
 * с крупным шрифтом орбита уменьшается, а если и этого мало, страница прокручивается.
 * На боку и на широком планшете орбита встаёт слева, остальное — справа.
 */
@Composable
fun OrbitPage(
    edges: Edges,
    orbit: @Composable () -> Unit,
    status: @Composable () -> Unit,
    controls: @Composable () -> Unit,
) {
    val compact = LocalCompact.current
    val frame = LocalFrame.current
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val room = maxHeight - edges.top - edges.bottom
        if (frame.table != null && frame.table > edges.top + 160.dp) {
            // Телефон стоит полусложенным: орбита на верхней половине, кнопки на нижней.
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(frame.table).fillMaxWidth().padding(top = edges.top, bottom = 12.dp), contentAlignment = Alignment.Center) { Whole(orbit) }
                // На широком экране нижняя половина невысокая: слова и кнопки встают рядом.
                if (this@BoxWithConstraints.maxWidth >= 600.dp) Row(
                    Modifier.weight(1f).widthIn(max = 860.dp).padding(top = 14.dp, bottom = edges.bottom),
                    horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { status() }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) { controls() }
                } else Column(
                    Modifier.weight(1f).widthIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(top = 14.dp, bottom = edges.bottom),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) { status(); controls() }
            }
            return@BoxWithConstraints
        }
        if (frame.book != null) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(frame.book).fillMaxHeight().padding(start = 20.dp, end = 20.dp, top = edges.top, bottom = edges.base), contentAlignment = Alignment.Center) { Whole(orbit) }
                Box(Modifier.weight(1f).fillMaxHeight().padding(top = edges.top, bottom = edges.bottom), contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.widthIn(max = 480.dp).heightIn(min = room).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
                    ) { Brand(); status(); controls() }
                }
            }
            return@BoxWithConstraints
        }
        if (maxWidth > room * 1.15f && maxWidth >= 480.dp) {
            // Орбите хватает квадрата по высоте, остальное место нужнее словам и кнопкам.
            val planet = minOf(maxWidth * if (compact) 0.41f else 0.45f, room + 20.dp)
            Row(
                Modifier.fillMaxSize().padding(top = edges.top, bottom = edges.bottom).padding(horizontal = if (compact) 14.dp else 24.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 18.dp else 28.dp),
            ) {
                Box(Modifier.width(planet).fillMaxHeight().padding(vertical = 10.dp), contentAlignment = Alignment.Center) { Whole(orbit) }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Column(
                    Modifier.widthIn(max = 460.dp).heightIn(min = room).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                ) { Brand(); status(); controls() } }
            }
            return@BoxWithConstraints
        }
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = edges.top, bottom = edges.bottom), contentAlignment = Alignment.TopCenter) {
            Layout(
                contents = listOf({ if (!compact) Brand() }, orbit, { Box(Modifier.fillMaxWidth()) { status() } }, { Box(Modifier.fillMaxWidth()) { controls() } }),
                modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 20.dp),
            ) { (brand, planet, words, buttons), constraints ->
                val width = constraints.maxWidth
                val loose = Constraints(maxWidth = width)
                val top = brand.firstOrNull()?.measure(loose)
                val head = top?.height ?: 0
                val middle = words.first().measure(loose)
                val low = buttons.first().measure(loose)
                val height = room.roundToPx()
                val gap = (if (compact) 6 else 14).dp.roundToPx()
                val free = height - head - middle.height - low.height - gap * 2
                // Кольцу можно заходить на боковые поля страницы.
                val widest = minOf(width + 24.dp.roundToPx(), 640.dp.roundToPx())
                // Открыта клавиатура: поле ввода важнее картинки, поэтому орбита может исчезнуть совсем.
                val least = if (!typing) minOf(170.dp.roundToPx(), widest) else if (free > 120.dp.roundToPx()) free.coerceAtMost(widest) else 0
                val side = free.coerceIn(least, widest)
                val disk = planet.first().measure(Constraints.fixed(side, side))
                val total = maxOf(height, head + side + middle.height + low.height + gap * 2)
                val slack = (total - head - side - middle.height - low.height - gap * 2).coerceAtLeast(0)
                layout(width, total) {
                    top?.place(0, 0)
                    val y = head + (slack * 0.36f).roundToInt()
                    disk.place((width - side) / 2, y)
                    middle.place(0, y + side + gap + (slack * 0.16f).roundToInt())
                    low.place(0, total - low.height)
                }
            }
        }
    }
}
