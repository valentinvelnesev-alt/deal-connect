package com.dealands.connect.model

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Журналы. Лежат в закрытой папке приложения и никуда не отправляются. Туннель и доступ пишет само ядро. */
enum class Journal(private val file: String) {
    Connection("connection.log"), Tunnel("tunnel.log"), Access("access.log"), Subscription("subscription.log");

    fun path(context: Context): File = File(File(context.filesDir, "logs").apply { mkdirs() }, file)

    fun add(context: Context, text: String) {
        runCatching {
            val time = SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.ROOT).format(Date())
            FileOutputStream(path(context), true).use { it.write("$time $text\n".toByteArray()) }
        }
    }

    /** Последние строки, новые сверху. */
    fun tail(context: Context, bytes: Int = 120_000): List<String> = runCatching {
        val lines = end(path(context), bytes).toString(Charsets.UTF_8).lines().filter(String::isNotBlank)
        lines.asReversed()
    }.getOrDefault(emptyList())

    fun clear(context: Context) { runCatching { FileOutputStream(path(context)).close() } }

    companion object {
        private const val MOST = 1_500_000L

        /** Ядро пишет без остановки, поэтому слишком длинный файл укорачиваем прямо на месте. */
        fun trim(context: Context) {
            for (journal in entries) runCatching {
                val file = journal.path(context)
                if (file.length() < MOST) return@runCatching
                val rest = end(file, 200_000)
                RandomAccessFile(file, "rw").use { it.setLength(0); it.write(rest) }
            }
        }

        private fun end(file: File, bytes: Int): ByteArray {
            if (!file.exists()) return ByteArray(0)
            return RandomAccessFile(file, "r").use {
                val from = (it.length() - bytes).coerceAtLeast(0)
                it.seek(from)
                val data = ByteArray((it.length() - from).toInt())
                it.readFully(data)
                // Первая строка обычно обрезана на полуслове.
                if (from == 0L) data else data.copyOfRange((data.indexOf('\n'.code.toByte()) + 1).coerceAtMost(data.size), data.size)
            }
        }
    }
}
