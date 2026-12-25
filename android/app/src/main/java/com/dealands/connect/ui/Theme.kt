package com.dealands.connect.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.dealands.connect.R
import com.dealands.connect.model.Lang
import com.dealands.connect.model.TextSize
import com.dealands.connect.model.ThemeChoice
import com.dealands.connect.model.tr
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToLong

/** Цвета личного кабинета: «Графит» в тёмной теме, «Жемчуг» в светлой. */
@Immutable
data class Palette(
    val dark: Boolean,
    val base: Color, val card: Color,
    val ink: Color, val ink2: Color, val ink3: Color,
    val chip: Color, val hairline: Color,
    val orbit: Color, val orbitEnd: Color, val accent: Color,
    val mint: Color, val amber: Color, val danger: Color,
    /** Светлые кнопки и панель разделов. */
    val glassTop: Color, val glassLow: Color,
    /** Блик по краю стекла, краска живого стекла и капля под выбранным разделом. */
    val rim: Color, val liquid: Color, val drop: Color,
)

private val Graphite = Palette(
    dark = true,
    base = Color(0xFF101217), card = Color(0xFF1B1E25),
    ink = Color(0xFFF3F5F9), ink2 = Color(0xFFB4BDCE), ink3 = Color(0xFF929CAF),
    chip = Color(0x1AA4B7DF), hairline = Color(0x26B6C4DF),
    orbit = Color(0xFF8FB4FF), orbitEnd = Color(0xFF82DCFF), accent = Color(0xFFA2C2FF),
    mint = Color(0xFF5CE0A0), amber = Color(0xFFF2C15A), danger = Color(0xFFFF8A94),
    glassTop = Color(0xFF262B36), glassLow = Color(0xFF1D212A),
    rim = Color(0x66D3DEF6), liquid = Color(0x8C1E232D), drop = Color(0x2EA9C2F5),
)

private val Pearl = Palette(
    dark = false,
    base = Color(0xFFEEF2FB), card = Color(0xFFFBFCFF),
    ink = Color(0xFF182235), ink2 = Color(0xFF39485E), ink3 = Color(0xFF516078),
    chip = Color(0x122A4A8A), hairline = Color(0x292C4778),
    orbit = Color(0xFF335BA1), orbitEnd = Color(0xFF237BCE), accent = Color(0xFF1E4697),
    mint = Color(0xFF0B7D5E), amber = Color(0xFF8A520A), danger = Color(0xFFAF2941),
    glassTop = Color(0xFFFFFFFF), glassLow = Color(0xFFF5F8FF),
    rim = Color(0x383C5C96), liquid = Color(0xA6FBFCFF), drop = Color(0x1F2C5FE8),
)

/** Синий шлема. */
object Helmet {
    val base = Color(0xFF2C5FE8)
    val high = Color(0xFF4479FF)
    val low = Color(0xFF1B46D6)
    val brush = Brush.verticalGradient(listOf(high, low))
}

/** Низкий экран: старый маленький телефон или разделённый экран. Отступы и кнопки становятся ниже. */
val LocalCompact = staticCompositionLocalOf { false }

val LocalPalette = staticCompositionLocalOf { Graphite }
val ink: Palette @Composable get() = LocalPalette.current

@Composable
fun isDark(choice: ThemeChoice): Boolean = when (choice) {
    ThemeChoice.System -> isSystemInDarkTheme()
    ThemeChoice.Light -> false
    ThemeChoice.Dark -> true
}

@Composable
fun DealTheme(dark: Boolean, size: TextSize, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    // Крупный системный шрифт поддерживаем, но не дальше полутора раз: дальше слова уже не помещаются в кнопки.
    // На узких телефонах всё чуть меньше сразу: и буквы, и кнопки, и отступы. Поэтому вид там такой же, как на обычных.
    val narrow = (LocalConfiguration.current.smallestScreenWidthDp / 400f).coerceIn(0.86f, 1f)
    val capped = remember(density, narrow, size) { Density(density.density * narrow, (density.fontScale * size.scale).coerceIn(0.8f, 1.5f)) }
    CompositionLocalProvider(LocalPalette provides if (dark) Graphite else Pearl, LocalDensity provides capped, content = content)
}

/** Unbounded, фирменный шрифт заголовков. */
private val unbounded = FontFamily(
    Font(R.font.unbounded_bold, FontWeight.Bold),
    Font(R.font.unbounded_extrabold, FontWeight.ExtraBold),
    Font(R.font.unbounded_black, FontWeight.Black),
)

fun display(size: Int, color: Color, weight: FontWeight = FontWeight.ExtraBold) = TextStyle(
    color = color, fontSize = size.sp, fontFamily = unbounded, fontWeight = weight, letterSpacing = (-0.035).em, lineHeight = 1.2.em,
)

fun text(size: Int, color: Color, weight: FontWeight = FontWeight.SemiBold, line: TextUnit = 1.32.em) =
    TextStyle(color = color, fontSize = size.sp, fontWeight = weight, lineHeight = line)

object Format {
    private val russian = Locale.forLanguageTag("ru-RU")
    val locale: Locale get() = if (Lang.english) Locale.UK else russian

    fun size(bytes: Long): String {
        var value = bytes / 1000.0
        val units = if (Lang.english) listOf("KB", "MB", "GB", "TB") else listOf("КБ", "МБ", "ГБ", "ТБ")
        var unit = 0
        while (value >= 999.5 && unit < units.lastIndex) { value /= 1000; unit++ }
        val whole = (value * 10).roundToLong() % 10 == 0L
        val digits = if (unit == 0 || value >= 100 || whole) 0 else 1
        return String.format(locale, "%.${digits}f %s", value, units[unit])
    }

    fun speed(bytesPerSecond: Long): String {
        val mbit = bytesPerSecond * 8 / 1_000_000.0
        return String.format(locale, if (mbit < 9.95) "%.1f" else "%.0f", mbit) + tr(" Мбит/с", " Mbps")
    }

    fun date(time: Long): String = SimpleDateFormat("d MMMM yyyy", locale).format(Date(time))

    /** Время под VPN: «3 ч 12 мин». */
    fun duration(seconds: Long): String {
        val hours = seconds / 3600
        val minutes = seconds / 60 % 60
        return if (hours > 0) tr("$hours ч $minutes мин", "$hours h $minutes min") else tr("$minutes мин", "$minutes min")
    }

    fun clock(seconds: Long): String = String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
}

object Links {
    const val CABINET = "https://lk.dealands.com"
    const val BOT = "https://t.me/dealvpnbot"
    const val SUPPORT = "https://t.me/dealsupbot"
    const val CHANNEL = "https://t.me/dealvpnews"
    const val MAIL = "info@dealands.com"
    const val TERMS = "https://telegra.ph/Polzovatelskoe-soglashenie-11-04-48"
    const val PRIVACY = "https://telegra.ph/Politika-konfidencialnosti-11-04-92"
}
