package com.dealands.connect.model

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

/** Новая версия приложения. Описание лежит в одном файле на сайте. */
data class Update(val code: Int, val version: String, val russian: List<String>, val english: List<String>, val url: String, val sha256: String) {
    val notes get() = if (Lang.english) english.ifEmpty { russian } else russian

    companion object {
        const val ADDRESS = "https://dealands.com/app/android.json"
        /** APK берём только со своего сайта, даже если в описании окажется чужой адрес. */
        private const val HOME = "https://dealands.com/"
        private const val MAX = 120_000_000L

        fun read(json: JSONObject): Update? {
            val notes = json.optJSONObject("notes")
            return Update(
                json.optInt("code"), json.optString("version"),
                notes?.optJSONArray("ru")?.strings().orEmpty().take(4), notes?.optJSONArray("en")?.strings().orEmpty().take(4),
                json.optString("url"), json.optString("sha256").lowercase(),
            ).takeIf { it.code > 0 && it.version.isNotEmpty() && it.url.startsWith(HOME) && it.sha256.length == 64 }
        }

        private class Absent : IOException()

        /** `null`, если новее ничего нет. Когда проверить не вышло, бросает ошибку. */
        fun check(current: Int): Update? = try {
            open(ADDRESS) { http -> read(JSONObject(http.inputStream.bufferedReader().use { it.readText() })) }?.takeIf { it.code > current }
        } catch (_: Absent) {
            null
        }

        private fun <T> open(address: String, work: (HttpsURLConnection) -> T): T {
            val http = URL(address).openConnection() as HttpsURLConnection
            try {
                Certificates.factory?.let { http.sslSocketFactory = it }
                http.connectTimeout = 10_000
                http.readTimeout = 20_000
                http.instanceFollowRedirects = false
                if (http.responseCode == 404) throw Absent()
                if (http.responseCode != 200) throw IOException("code ${http.responseCode}")
                return work(http)
            } finally {
                http.disconnect()
            }
        }

        /** Скачивает APK и сверяет его с описанием. */
        fun download(context: Context, update: Update, progress: (Float) -> Unit): File {
            val file = File(context.cacheDir, "update.apk")
            val digest = MessageDigest.getInstance("SHA-256")
            open(update.url) { http ->
                val size = http.contentLength
                var done = 0L
                http.inputStream.use { from ->
                    file.outputStream().use { to ->
                        val part = ByteArray(64 * 1024)
                        while (true) {
                            val read = from.read(part)
                            if (read < 0) break
                            to.write(part, 0, read)
                            digest.update(part, 0, read)
                            done += read
                            if (done > MAX) throw IOException("too big")
                            if (size > 0) progress(done.toFloat() / size)
                        }
                    }
                }
            }
            val sum = digest.digest().joinToString("") { "%02x".format(it) }
            if (sum != update.sha256) { file.delete(); throw IOException("wrong file") }
            return file
        }

        /** Дальше спрашивает и ставит сама система. Чужую подпись она не примет. */
        fun install(context: Context, file: File) {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(context.packageName) }
            installer.openSession(installer.createSession(params)).use { session ->
                session.openWrite("app", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(context, 0, Intent(context, InstallReceiver::class.java), flags).intentSender)
            }
        }
    }
}

/** Ответ системы об установке: чаще всего это просьба показать её окно подтверждения. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE) != PackageInstaller.STATUS_PENDING_USER_ACTION) return
        @Suppress("DEPRECATION")
        val question = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)
        runCatching { context.startActivity(question?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
