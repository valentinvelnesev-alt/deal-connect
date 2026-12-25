package com.dealands.connect.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Язык интерфейса. Экран следит за ним сам и перерисовывается сразу после выбора. */
object Lang {
    var english by mutableStateOf(false)
}

/** Русский и английский текст стоят рядом: перевод нельзя забыть или потерять. */
fun tr(russian: String, english: String): String = if (Lang.english) english else russian
