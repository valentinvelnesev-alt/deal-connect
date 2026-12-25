package com.dealands.connect.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.dealands.connect.model.tr
import kotlin.math.roundToInt

/** Внутренняя страница: сверху название и кнопка назад, ниже содержимое. [back] пустой, когда страница стоит рядом со списком. */
@Composable
fun SubPage(
    title: String, edges: Edges, back: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {},
    scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(top = edges.top), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).heightIn(min = 46.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (back != null) RoundButton(Icon.Left, tr("Назад", "Back"), onClick = back)
            FitWords(title, display(20, ink.ink), Modifier.weight(1f).semantics { heading() })
            actions()
        }
        val base = Modifier.weight(1f).fillMaxWidth()
        Box(if (scroll) base.verticalScroll(rememberScrollState()) else base, contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = if (scroll) edges.bottom + 20.dp else 0.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp), content = content,
            )
        }
    }
}

/** Карточка со строками и подписью над ней. */
@Composable
fun Group(title: String? = null, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        title?.let { Words(it, text(13, ink.ink3), Modifier.padding(start = 18.dp)) }
        Column(Modifier.fillMaxWidth().card().padding(horizontal = 16.dp, vertical = 4.dp), content = content)
        note?.let { Words(it, text(13, ink.ink3, FontWeight.Medium), Modifier.padding(horizontal = 18.dp)) }
    }
}

/** Значок строки на мягкой плашке. */
@Composable
fun Tile(icon: Icon, color: Color = ink.accent) {
    Box(Modifier.size(38.dp).background(ink.chip, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { Glyph(icon, color, 20.dp) }
}

@Composable
fun Item(
    title: String, icon: Icon? = null, detail: String? = null, value: String? = null, color: Color = ink.ink,
    modifier: Modifier = Modifier, active: Boolean = false, trail: @Composable (() -> Unit)? = { Glyph(Icon.Forward, ink.ink3, 15.dp, 2.8f) }, onClick: (() -> Unit)?,
) {
    Row(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.press(onClick = onClick) else Modifier).heightIn(min = 58.dp).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        if (icon != null) Tile(icon, if (color == ink.ink) ink.accent else color)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // Одно слово по буквам не переносим: лучше чуть уменьшить.
            if (' ' in title) Words(title, text(16, if (active) ink.accent else color), lines = 2)
            else FitWords(title, text(16, if (active) ink.accent else color), least = 0.75f)
            detail?.let { Words(it, text(13, ink.ink2, FontWeight.Medium), lines = 3) }
        }
        value?.let { FitWords(it, text(14, ink.ink3, FontWeight.Medium), Modifier.widthIn(max = if (LocalFrame.current.book != null) 76.dp else 150.dp), least = 0.8f) }
        trail?.invoke()
    }
}

/** Выбор одного из нескольких: у выбранного синяя галочка. */
@Composable
fun Choice(title: String, detail: String? = null, chosen: Boolean, extra: @Composable (() -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().semantics { selected = chosen }.press(role = Role.RadioButton, onClick = onClick).heightIn(min = 56.dp).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Words(title, text(16, ink.ink), lines = 2)
            detail?.let { Words(it, text(13, ink.ink2, FontWeight.Medium)) }
        }
        extra?.invoke()
        Mark(chosen)
    }
}

@Composable
fun Mark(on: Boolean) {
    val p = ink
    Box(
        Modifier.size(26.dp).then(if (on) Modifier.background(Helmet.brush, CircleShape) else Modifier.background(p.chip, CircleShape)),
        contentAlignment = Alignment.Center,
    ) { if (on) Glyph(Icon.Check, Color.White, 16.dp, 3.4f) }
}

@Composable
fun Toggle(title: String, detail: String? = null, on: Boolean, enabled: Boolean = true, icon: Icon? = null, onChange: (Boolean) -> Unit) {
    val shade = if (enabled) 1f else 0.45f
    Row(
        Modifier.fillMaxWidth().toggleable(on, null, null, enabled, Role.Switch, onChange).heightIn(min = 58.dp).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        if (icon != null) Tile(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Words(title, text(16, ink.ink.copy(alpha = shade)))
            detail?.let { Words(it, text(13, ink.ink2.copy(alpha = shade), FontWeight.Medium)) }
        }
        Switch(on && enabled)
    }
}

/** Переключатель из двух-трёх положений. */
@Composable
fun <T> Segments(items: List<Pair<T, String>>, current: T, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    val p = ink
    Row(modifier.fillMaxWidth().background(p.chip, Pill).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for ((value, title) in items) {
            val active = value == current
            val color by animateColorAsState(if (active) Color.White else p.ink2, label = "segment")
            Box(
                Modifier.weight(title.length.coerceIn(7, 14).toFloat()).semantics { selected = active }.press(role = Role.RadioButton) { onPick(value) }
                    .then(if (active) Modifier.background(Helmet.brush, Pill) else Modifier).heightIn(min = 44.dp).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) { FitWords(title, text(14, color), center = true) }
        }
    }
}

/** Ползунок с целыми значениями. */
@Composable
fun Slider(value: Int, range: IntRange, label: String, onChange: (Int) -> Unit) {
    val p = ink
    val change by rememberUpdatedState(onChange)
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(48.dp).semantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), range.first.toFloat()..range.last.toFloat(), range.last - range.first - 1)
            setProgress { change(it.roundToInt().coerceIn(range)); true }
        }.pointerInput(range) {
            fun pick(x: Float) = change((range.first + (x / size.width).coerceIn(0f, 1f) * (range.last - range.first)).roundToInt())
            detectTapGestures { pick(it.x) }
        }.pointerInput(range) {
            detectHorizontalDragGestures { touch, _ ->
                touch.consume()
                change((range.first + (touch.position.x / size.width).coerceIn(0f, 1f) * (range.last - range.first)).roundToInt())
            }
        },
        contentAlignment = Alignment.CenterStart,
    ) {
        val part = (value - range.first).toFloat() / (range.last - range.first)
        val run = maxWidth - 26.dp
        Spacer(Modifier.fillMaxWidth().height(6.dp).background(p.chip, Pill))
        Spacer(Modifier.width(run * part + 13.dp).height(6.dp).background(Helmet.brush, Pill))
        Box(Modifier.offset { IntOffset((run * part).roundToPx(), 0) }.size(26.dp).background(Helmet.brush, CircleShape).padding(7.dp).background(Color.White, CircleShape))
    }
}

@Composable
fun Input(
    value: String, hint: String, modifier: Modifier = Modifier, many: Boolean = false, address: Boolean = true, icon: Icon? = null,
    onDone: () -> Unit = {}, onChange: (String) -> Unit,
) {
    val p = ink
    val focus = LocalFocusManager.current
    BasicTextField(
        value, onChange, modifier.fillMaxWidth().semantics { contentDescription = hint.lineSequence().first() },
        textStyle = text(15, p.ink, FontWeight.Medium, if (many) 1.5.em else 1.32.em), singleLine = !many, minLines = if (many) 3 else 1, maxLines = if (many) 9 else 1,
        cursorBrush = SolidColor(Helmet.high),
        keyboardOptions = KeyboardOptions(keyboardType = if (address) KeyboardType.Uri else KeyboardType.Text, autoCorrectEnabled = !address, imeAction = if (many) ImeAction.Default else ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus(); onDone() }),
        decorationBox = { field ->
            Row(
                Modifier.background(p.chip, RoundedCornerShape(18.dp)).heightIn(min = 50.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = if (many) Alignment.Top else Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (icon != null) Glyph(icon, p.ink3, 19.dp)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Words(hint, text(15, p.ink3, FontWeight.Medium, if (many) 1.5.em else 1.32.em), lines = if (many) 4 else 1)
                    field()
                }
            }
        },
    )
}

// MARK: нижняя панель для вопросов и коротких списков

class SheetHost {
    internal var content by mutableStateOf<(@Composable () -> Unit)?>(null)
    /** Показанное держим до конца анимации, иначе панель опустела бы раньше, чем уехала. */
    internal var last by mutableStateOf<@Composable () -> Unit>({})

    fun show(content: @Composable () -> Unit) { last = content; this.content = content }
    fun close() { content = null }
}

val LocalSheet = staticCompositionLocalOf { SheetHost() }

@Composable
fun BoxScope.SheetLayer(host: SheetHost, edges: Edges) {
    val open = host.content != null
    val frame = LocalFrame.current
    BackHandler(open) { host.close() }
    AnimatedVisibility(open, Modifier.matchParentSize(), enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
        Spacer(Modifier.fillMaxSize().background(Color(0x99060A14)).clickable(remember { MutableInteractionSource() }, null) { host.close() })
    }
    AnimatedVisibility(
        open, Modifier.align(Alignment.BottomCenter).padding(start = frame.book ?: 0.dp),
        enter = slideInVertically(tween(280)) { it } + fadeIn(tween(200)), exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(200)),
    ) {
        Column(
            Modifier.padding(start = 12.dp, end = 12.dp, bottom = edges.base + 12.dp).widthIn(max = 480.dp).fillMaxWidth().card()
                .clickable(remember { MutableInteractionSource() }, null) {}.verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { host.last() }
    }
}

/** Вопрос перед удалением. */
fun SheetHost.ask(title: String, detail: String, action: String, onYes: () -> Unit) = show {
    Words(title, display(19, ink.ink))
    Words(detail, text(15, ink.ink2, FontWeight.Medium))
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Wide(tr("Отмена", "Cancel"), Modifier.weight(1f)) { close() }
        Wide(action, Modifier.weight(1f), danger = true) { close(); onYes() }
    }
}

/** Кнопка во всю ширину: обычная, синяя или с красной подписью. */
@Composable
fun Wide(title: String, modifier: Modifier = Modifier, icon: Icon? = null, main: Boolean = false, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val p = ink
    val color = if (main) Color.White else if (danger) p.danger else p.ink
    val shade = if (enabled) 1f else 0.5f
    val base = modifier.fillMaxWidth().press(enabled, onClick = onClick)
    Row(
        (if (main) base.graphicsLayer { alpha = shade }.helmet() else base.background(p.chip, Pill))
            .heightIn(min = 52.dp).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Glyph(icon, color, 19.dp)
        FitWords(title, text(15, color.copy(alpha = shade)))
    }
}
