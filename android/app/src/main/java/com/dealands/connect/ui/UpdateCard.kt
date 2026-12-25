package com.dealands.connect.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dealands.connect.model.AppModel
import com.dealands.connect.model.Update
import com.dealands.connect.model.tr

/** Маленькое окошко сверху: вышла новая версия, что в ней нового, «Обновить» или «Позже». */
@Composable
fun BoxScope.UpdateCard(model: AppModel, top: Dp) {
    val update = model.update
    // Текст держим до конца анимации: окошко уезжает целиком.
    var shown by remember { mutableStateOf<Update?>(null) }
    LaunchedEffect(update) { if (update != null) shown = update }
    AnimatedVisibility(
        update != null, Modifier.align(Alignment.TopCenter).padding(start = LocalFrame.current.book ?: 0.dp),
        enter = slideInVertically(spring(0.8f, 300f)) { -it } + fadeIn(tween(200)), exit = slideOutVertically(tween(220)) { -it } + fadeOut(tween(180)),
    ) {
        val item = shown ?: update ?: return@AnimatedVisibility
        val p = ink
        val progress = model.updateProgress
        Column(
            Modifier.padding(start = 16.dp, end = 16.dp, top = top + 8.dp).widthIn(max = 380.dp).fillMaxWidth()
                .shadow(16.dp, CardShape, ambientColor = Color(0x55101830), spotColor = Color(0x55101830)).card().animateContentSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Words(tr("Вышла версия ${item.version}", "Version ${item.version} is out"), text(16, p.ink, FontWeight.Bold))
            if (item.notes.isNotEmpty()) Words(item.notes.joinToString("\n") { "• $it" }, text(14, p.ink2, FontWeight.Medium), lines = 6)
            model.updateProblem?.let { Words(it, text(13, p.danger)) }
            if (progress != null) Box(Modifier.heightIn(min = 40.dp), contentAlignment = Alignment.Center) { Bar(progress) }
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Small(tr("Обновить", "Update"), true, Modifier.weight(1f)) { model.installUpdate() }
                Small(tr("Позже", "Later"), false, Modifier.weight(1f)) { model.postponeUpdate() }
            }
        }
    }
}

@Composable
private fun Small(title: String, main: Boolean, modifier: Modifier, onClick: () -> Unit) = Box(
    modifier.press(onClick = onClick).then(if (main) Modifier.background(Helmet.brush, Pill) else Modifier.background(ink.chip, Pill)).heightIn(min = 42.dp).padding(horizontal = 14.dp),
    contentAlignment = Alignment.Center,
) { FitWords(title, text(14, if (main) Color.White else ink.ink)) }
