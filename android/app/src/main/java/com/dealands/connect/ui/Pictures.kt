package com.dealands.connect.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dealands.connect.DealApp
import com.dealands.connect.R
import com.dealands.connect.model.Server
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

enum class Pose(val image: Int) {
    Flight(R.drawable.mascot_flight), Sleep(R.drawable.mascot_sleep), Loading(R.drawable.mascot_loading),
    Wave(R.drawable.mascot_wave), Discovery(R.drawable.mascot_discovery), Shield(R.drawable.mascot_shield), Expired(R.drawable.mascot_expired),
}

/** Картинки маскота читаются в фоне и держатся в памяти: смена позы не должна подвешивать экран. */
object MascotStore {
    private val ready = LruCache<Pose, ImageBitmap>(5)

    fun cached(pose: Pose): ImageBitmap? = ready[pose]

    suspend fun load(context: Context, pose: Pose): ImageBitmap = ready[pose] ?: withContext(Dispatchers.Default) {
        // На планшете маскот крупнее, чем рассчитано для его плотности экрана: берём самую подробную картинку.
        val large = context.resources.configuration.smallestScreenWidthDp >= 600
        val source = if (large) context.createConfigurationContext(Configuration(context.resources.configuration).apply { densityDpi = 640 }).resources else context.resources
        val plain = BitmapFactory.decodeResource(source, pose.image)
        // Такая копия лежит только в памяти видеоядра и не занимает место второй раз.
        val fast = if (Build.VERSION.SDK_INT >= 28) plain.copy(Bitmap.Config.HARDWARE, false) else null
        if (fast != null) plain.recycle()
        (fast ?: plain).asImageBitmap().also { it.prepareToDraw(); ready.put(pose, it) }
    }
}

@Composable
fun Mascot(pose: Pose, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var image by remember(pose) { mutableStateOf(MascotStore.cached(pose)) }
    LaunchedEffect(pose) { if (image == null) image = MascotStore.load(context, pose) }
    Box(modifier) {
        image?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), filterQuality = FilterQuality.Medium) }
    }
}

/** Маскот, который плавно меняет позу. */
@Composable
fun LiveMascot(pose: Pose, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // Следующие позы готовим заранее, чтобы при нажатии кнопки картинка уже была.
    LaunchedEffect(Unit) { for (next in listOf(pose, Pose.Loading, Pose.Flight, Pose.Sleep)) MascotStore.load(context, next) }
    AnimatedContent(
        pose, modifier, contentAlignment = Alignment.Center, label = "pose",
        transitionSpec = {
            (fadeIn(tween(380)) + scaleIn(tween(380), initialScale = 0.9f)) togetherWith (fadeOut(tween(220)) + scaleOut(tween(220), targetScale = 0.95f))
        },
    ) { Mascot(it, Modifier.fillMaxSize()) }
}

/** Круглые флаги. Свои нарисованы сразу под круг, для редких стран берём флаг из системного шрифта. Готовится один раз, дальше это обычная картинка. */
object Flags {
    private val ready = LruCache<String, ImageBitmap>(64)
    private const val DRAFT = 240

    fun image(server: Server, side: Int): ImageBitmap? {
        val code = server.country ?: return null
        val key = "$code$side"
        ready[key]?.let { return it }
        val square = own(code, side) ?: server.flag?.let(::system) ?: return null
        val result = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(side / square.width.toFloat(), side / square.height.toFloat()) })
        }
        Canvas(result).drawCircle(side / 2f, side / 2f, side / 2f, paint)
        return result.asImageBitmap().also { ready.put(key, it) }
    }

    private fun own(code: String, side: Int): Bitmap? = runCatching {
        // «UK» вместо «GB» пишут часто.
        val name = code.lowercase().let { if (it == "uk") "gb" else it }
        var picture = DealApp.context.assets.open("flags/$name.webp").use(BitmapFactory::decodeStream)
        // Уменьшаем не больше чем вдвое за раз: иначе тонкие полосы и звёзды рассыпаются.
        while (picture.width >= side * 2) picture = Bitmap.createScaledBitmap(picture, picture.width / 2, picture.height / 2, true)
        picture
    }.getOrNull()

    private fun system(flag: String): Bitmap? {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (!paint.hasGlyph(flag)) return null
        paint.textSize = DRAFT * 0.72f
        paint.textAlign = Paint.Align.CENTER
        val draft = Bitmap.createBitmap(DRAFT, DRAFT, Bitmap.Config.ARGB_8888)
        Canvas(draft).drawText(flag, DRAFT / 2f, DRAFT * 0.75f, paint)
        val ink = inkOf(draft) ?: return null
        // Берём середину полотнища: волнистый край и поля вокруг флага в круг не попадают.
        val crop = (ink.height() * 0.8f).roundToInt()
        return Bitmap.createBitmap(draft, (ink.centerX() - crop / 2).coerceAtLeast(0), (ink.centerY() - crop / 2).coerceAtLeast(0), crop, crop)
    }

    private fun inkOf(bitmap: Bitmap): Rect? {
        val w = bitmap.width
        val pixels = IntArray(w * bitmap.height)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, bitmap.height)
        val box = Rect(w, bitmap.height, 0, 0)
        for (i in pixels.indices) if (pixels[i] ushr 24 > 128) {
            box.left = minOf(box.left, i % w); box.right = max(box.right, i % w + 1)
            box.top = minOf(box.top, i / w); box.bottom = max(box.bottom, i / w + 1)
        }
        return box.takeIf { it.width() > 8 && it.height() > 8 }
    }
}

@Composable
fun FlagCircle(server: Server, size: Dp) {
    val side = with(LocalDensity.current) { size.roundToPx() }
    val image = remember(server.country, side) { Flags.image(server, side) }
    Box(Modifier.size(size).border(0.7.dp, ink.ink.copy(alpha = 0.2f), CircleShape), contentAlignment = Alignment.Center) {
        if (image != null) Image(image, contentDescription = null, modifier = Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize().background(Helmet.brush, CircleShape), contentAlignment = Alignment.Center) {
            Glyph(Icon.Bolt, androidx.compose.ui.graphics.Color.White, size * 0.5f)
        }
    }
}
