package com.dealands.connect.model

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Трафик и время под VPN по дням. Пишет VPN-сервис, читает экран. */
object Statistics {
    data class Day(val time: Long, val down: Long = 0, val up: Long = 0, val seconds: Long = 0) {
        val total get() = down + up
    }

    private const val KEEP = 62
    private fun file(context: Context) = AtomicFile(File(context.filesDir, "statistics.json"))
    private fun format() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)

    private fun load(context: Context): JSONObject =
        runCatching { JSONObject(file(context).readFully().toString(Charsets.UTF_8)) }.getOrDefault(JSONObject())

    fun add(context: Context, down: Long, up: Long, seconds: Long) {
        if (down <= 0 && up <= 0 && seconds <= 0) return
        val all = load(context)
        val key = format().format(Date())
        val old = all.optJSONArray(key)
        all.put(key, JSONArray(listOf(down, up, seconds).mapIndexed { index, value -> value.coerceAtLeast(0) + (old?.optLong(index) ?: 0) }))
        all.keys().asSequence().toList().sorted().dropLast(KEEP).forEach(all::remove)
        runCatching { file(context).put(all.toString()) }
    }

    /** Последние [count] дней подряд, сегодняшний — последний. Дни без VPN идут с нулями. */
    fun days(context: Context, count: Int): List<Day> {
        val all = load(context)
        val format = format()
        val day = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1 - count) }
        return List(count) {
            val time = day.timeInMillis
            val item = all.optJSONArray(format.format(Date(time)))
            day.add(Calendar.DAY_OF_YEAR, 1)
            Day(time, item?.optLong(0) ?: 0, item?.optLong(1) ?: 0, item?.optLong(2) ?: 0)
        }
    }

    fun clear(context: Context) = file(context).delete()
}
