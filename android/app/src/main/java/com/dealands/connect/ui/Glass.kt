package com.dealands.connect.ui

import android.app.ActivityManager
import android.content.Context
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toIntSize

/** Высота панели разделов и просвет между блоками внизу экрана: одинаковый везде. */
val BarHeight = 56.dp
val Gap = 12.dp

/** Блик по краю стекла: сверху ярче, посередине почти пропадает, снизу лёгкий отсвет. */
@Composable
fun rim(): Brush {
    val p = ink
    return remember(p) { Brush.verticalGradient(0f to p.rim, 0.45f to p.rim.copy(alpha = p.rim.alpha * 0.28f), 1f to p.rim.copy(alpha = p.rim.alpha * 0.55f)) }
}

/** Страница под стеклом. Записывается один раз, панель рисует ту же запись размытой и преломлённой. */
class Scene(val layer: GraphicsLayer?) {
    var origin by mutableStateOf(Offset.Zero)
}

/** Живое стекло есть с Android 12. На слабых телефонах панель просто плотнее. */
@Composable
fun rememberScene(context: Context): Scene {
    val layer = rememberGraphicsLayer()
    return remember(layer) {
        val weak = (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).isLowRamDevice
        Scene(layer.takeIf { Build.VERSION.SDK_INT >= 31 && !weak })
    }
}

fun Modifier.record(scene: Scene): Modifier {
    val layer = scene.layer ?: return this
    return onGloballyPositioned { scene.origin = it.positionInRoot() }.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }
}

/** Стекло как на айфоне: сквозь него видна страница, у края изображение изгибается. */
fun Modifier.liquid(scene: Scene): Modifier = composed {
    val p = ink
    val rim = rim()
    val glass = rememberGraphicsLayer()
    var at by remember { mutableStateOf(Offset.Unspecified) }
    var made by remember { mutableStateOf<Pair<Size, RenderEffect?>>(Size.Zero to null) }
    val page = scene.layer
    onGloballyPositioned { at = it.positionInRoot() }.drawWithContent {
        val round = CornerRadius(size.minDimension / 2)
        if (page != null && at.isSpecified && Build.VERSION.SDK_INT >= 31) {
            if (made.first != size) made = size to effect(size, density)
            glass.record(size.toIntSize()) {
                drawRect(p.base)
                translate(scene.origin.x - at.x, scene.origin.y - at.y) { drawLayer(page) }
            }
            glass.renderEffect = made.second
            glass.setRoundRectOutline(Offset.Zero, size, round.x)
            glass.clip = true
            drawLayer(glass)
            drawRoundRect(p.liquid, cornerRadius = round)
        } else drawRoundRect(Brush.verticalGradient(listOf(p.glassTop, p.glassLow)), cornerRadius = round)
        edge(rim, round)
        drawContent()
    }
}

private fun DrawScope.edge(brush: Brush, round: CornerRadius) {
    val w = density
    drawRoundRect(brush, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(round.x - w / 2), style = Stroke(w))
}

@RequiresApi(31)
private fun effect(size: Size, density: Float): RenderEffect {
    val blur = android.graphics.RenderEffect.createBlurEffect(7 * density, 7 * density, android.graphics.Shader.TileMode.CLAMP)
    if (Build.VERSION.SDK_INT < 33) return blur.asComposeRenderEffect()
    return android.graphics.RenderEffect.createChainEffect(lens(size, density), blur).asComposeRenderEffect()
}

@RequiresApi(33)
private fun lens(size: Size, density: Float): android.graphics.RenderEffect {
    val shader = RuntimeShader(LENS)
    shader.setFloatUniform("size", size.width, size.height)
    shader.setFloatUniform("radius", size.minDimension / 2)
    shader.setFloatUniform("depth", 17 * density)
    return android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "page")
}

/** Край капсулы работает как выпуклая линза: чем ближе к нему, тем сильнее сдвиг, и цвета чуть расходятся. */
private const val LENS = """
uniform shader page;
uniform float2 size;
uniform float radius;
uniform float depth;

float away(float2 p) {
    float2 q = abs(p - size * 0.5) - size * 0.5 + radius;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

half4 main(float2 p) {
    float inside = clamp(-away(p) / depth, 0.0, 1.0);
    if (inside >= 1.0) return page.eval(p);
    float2 slope = float2(away(p + float2(1.0, 0.0)) - away(p - float2(1.0, 0.0)), away(p + float2(0.0, 1.0)) - away(p - float2(0.0, 1.0)));
    float2 way = slope / max(length(slope), 0.001);
    float k = 1.0 - inside;
    float2 shift = way * (1.0 - sqrt(1.0 - k * k)) * depth * 1.5;
    half4 c = page.eval(p - shift);
    c.r = page.eval(p - shift * 1.12).r;
    c.b = page.eval(p - shift * 0.88).b;
    return c;
}
"""

/** Панель разделов. Выбранный раздел лежит под стеклянной каплей: она перетекает к новому месту, передний край бежит быстрее заднего. */
@Composable
fun Tabs(scene: Scene, page: Page, upright: Boolean, modifier: Modifier = Modifier, onPick: (Page) -> Unit) {
    val p = ink
    val rim = rim()
    val index = page.ordinal
    var last by remember { mutableIntStateOf(index) }
    val ahead = index >= last
    LaunchedEffect(index) { last = index }
    val quick = spring<Float>(0.8f, 620f)
    val slow = spring<Float>(0.86f, 240f)
    val from by animateFloatAsState(index.toFloat(), if (ahead) slow else quick, label = "from")
    val to by animateFloatAsState(index + 1f, if (ahead) quick else slow, label = "to")
    val drop = Modifier.drawWithContent {
        val count = Page.entries.size
        val a = from.coerceAtLeast(0f) / count
        val b = to.coerceAtMost(count.toFloat()) / count
        val start = if (upright) Offset(0f, a * size.height) else Offset(a * size.width, 0f)
        val area = if (upright) Size(size.width, (b - a) * size.height) else Size((b - a) * size.width, size.height)
        val round = CornerRadius(if (upright) 22.dp.toPx() else size.height / 2)
        val w = density
        drawRoundRect(p.drop, start, area, round)
        drawRoundRect(rim, start + Offset(w / 2, w / 2), Size(area.width - w, area.height - w), round, alpha = 0.7f, style = Stroke(w))
        drawContent()
    }
    if (upright) Column(modifier.width(76.dp).glass(RoundedCornerShape(26.dp)).padding(4.dp).then(drop)) {
        Page.entries.forEach { Tab(it, it == page, Modifier.fillMaxWidth().height(58.dp)) { onPick(it) } }
    } else Row(modifier.widthIn(max = 288.dp).fillMaxWidth().height(BarHeight).liquid(scene).padding(4.dp).then(drop)) {
        Page.entries.forEach { Tab(it, it == page, Modifier.weight(1f).fillMaxHeight()) { onPick(it) } }
    }
}

@Composable
private fun Tab(page: Page, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val color = if (active) ink.accent else ink.ink2
    Column(
        modifier.semantics { selected = active }.press(role = Role.Tab, onClick = onClick).padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
    ) {
        Glyph(page.icon, color, 21.dp, 2f)
        Box { FitWords(page.title, text(11, color), center = true) }
    }
}
