package com.dealands.connect.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker

/** Свободное место вокруг содержимого: вырезы экрана и системные полосы. [bottom] учитывает и панель разделов, [base] — нет. */
class Edges(val top: Dp, val bottom: Dp, val base: Dp = bottom)

/**
 * Как поделить экран.
 * [book] — ширина левой половины, если экран раскрыт как книга: ничего не попадает на сгиб.
 * [table] — высота верхней половины, если телефон стоит полусложенным, как ноутбук.
 */
class Frame(val book: Dp? = null, val table: Dp? = null)

val LocalFrame = staticCompositionLocalOf { Frame() }

/** Сгиб складного телефона. На обычных телефонах его нет. */
@Composable
fun foldingFeature(): FoldingFeature? {
    val context = LocalContext.current
    val fold by produceState<FoldingFeature?>(null, context) {
        val activity = context.activity() ?: return@produceState
        // На телефонах без складного экрана производитель мог не поставить нужную часть системы.
        runCatching {
            WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { info ->
                value = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
            }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }
    return fold
}

/** Повторяет работу, только пока приложение видно: в фоне экран ничего не опрашивает. */
suspend fun LifecycleOwner.whileShown(work: suspend () -> Unit) = repeatOnLifecycle(Lifecycle.State.STARTED) { work() }

tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
