package com.dealands.connect.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dealands.connect.model.AppModel
import com.dealands.connect.model.Ping
import com.dealands.connect.model.Server
import com.dealands.connect.model.tr

@Composable
fun ServersScreen(model: AppModel, edges: Edges, done: () -> Unit) {
    val frame = LocalFrame.current
    if (frame.book != null) Row(Modifier.fillMaxSize()) {
        // Раскрытый экран: слева маскот и кнопки, справа список.
        Column(
            Modifier.width(frame.book).fillMaxHeight().padding(start = 26.dp, end = 26.dp, top = edges.top, bottom = edges.base),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Mascot(Pose.Discovery, Modifier.widthIn(max = 320.dp).fillMaxWidth().weight(1f, fill = false).aspectRatio(1f, matchHeightConstraintsFirst = true))
            FitWords(tr("Серверы", "Servers"), display(30, ink.ink), Modifier.semantics { heading() })
            Actions(model)
        }
        List(model, edges, Modifier.weight(1f), header = false, done)
    } else List(model, edges, Modifier.fillMaxSize(), header = true, done)
}

@Composable
private fun Actions(model: AppModel) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Chip(if (LocalCompact.current) tr("Пинг", "Ping") else tr("Проверить пинг", "Test ping"), Icon.Gauge, Modifier.weight(1f, fill = false), enabled = !model.isMeasuring) { model.measurePings() }
    RefreshButton(model.isLoading, model.refreshed) { model.refresh() }
}

/** Строка общей карточки: сервер или подпись между карточками. */
private class Line(val server: Server, val first: Boolean, val last: Boolean)

private fun lines(all: List<Server>): List<Line> = all.mapIndexed { index, server ->
    Line(server, all.getOrNull(index - 1)?.isLabel != false, all.getOrNull(index + 1)?.isLabel != false)
}

@Composable
private fun List(model: AppModel, edges: Edges, modifier: Modifier, header: Boolean, done: () -> Unit) {
    val all = model.subscription?.servers.orEmpty()
    val lines = remember(all) { lines(all) }
    val current = model.selected?.id
    LazyColumn(
        modifier, rememberLazyListState(), PaddingValues(start = 20.dp, end = 20.dp, top = edges.top + 10.dp, bottom = edges.bottom + 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (header) item(key = "header") {
            Box(Modifier.widthIn(max = 560.dp)) { PeekHeader(tr("Серверы", "Servers"), Pose.Discovery) { Actions(model) } }
        }
        model.problem?.let { item(key = "problem") { Words(it, text(14, ink.danger), Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(bottom = 12.dp, start = 6.dp)) } }
        // Строки рисуют свои куски общей карточки, поэтому длинный список не держит в памяти всё сразу.
        items(lines, key = { it.server.id }) { line ->
            val server = line.server
            if (server.isLabel) Words(server.title, text(14, ink.ink2), Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 10.dp).semantics { heading() })
            else Row(line, server.id == current, model.pings[server.id]) {
                model.select(server)
                done()
            }
        }
    }
}

@Composable
private fun Row(line: Line, active: Boolean, ping: Ping?, onClick: () -> Unit) {
    val p = ink
    val server = line.server
    val first = line.first
    val last = line.last
    Box(
        Modifier.widthIn(max = 560.dp).fillMaxWidth().clipToBounds().drawBehind {
            val radius = 28.dp.toPx()
            val top = if (first) 0f else -radius * 2
            val low = if (last) size.height else size.height + radius * 2
            val w = density
            drawRoundRect(p.card, Offset(0f, top), Size(size.width, low - top), CornerRadius(radius))
            drawRoundRect(p.hairline, Offset(w / 2, top + w / 2), Size(size.width - w, low - top - w), CornerRadius(radius), style = Stroke(w))
        }.padding(start = 6.dp, end = 6.dp, top = if (first) 6.dp else 1.dp, bottom = if (last) 6.dp else 1.dp),
    ) {
        // Выбранный сервер подсвечен целиком: отдельный значок не нужен, и пинг у всех стоит у самого края.
        Row(
            Modifier.fillMaxWidth().semantics { selected = active }.press(role = Role.RadioButton, onClick = onClick)
                .then(if (active) Modifier.background(p.drop, RowShape).border(1.dp, rim(), RowShape) else Modifier)
                .heightIn(min = 60.dp).padding(start = 10.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (LocalCompact.current) 10.dp else 14.dp),
        ) {
            FlagCircle(server, 40.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                FitWords(server.title, text(17, if (active) p.accent else p.ink), least = 0.76f)
                server.detail?.let { Words(it, text(13, p.ink2, FontWeight.Medium), lines = 1) }
            }
            PingLabel(ping)
        }
    }
}

private val RowShape = RoundedCornerShape(22.dp)
