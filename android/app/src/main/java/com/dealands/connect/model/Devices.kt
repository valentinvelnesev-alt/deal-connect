package com.dealands.connect.model

import org.json.JSONObject
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Устройство в подписке. [id] — короткая метка от кабинета, а не настоящий номер устройства. */
data class Device(val id: String, val name: String, val system: String, val isThis: Boolean)

data class DeviceList(val devices: List<Device>, val limit: Int)

/** Устройства подписки через личный кабинет. Войти не нужно: хватает ссылки подписки и номера этого телефона. */
object DevicesApi {
    private const val ADDRESS = "https://lk.dealands.com/api/app/devices"

    /** Кабинет ещё не умеет отвечать приложению. */
    class Missing : Exception()

    fun list(link: String, deviceId: String): DeviceList = ask(link, deviceId, null)

    /** Удаляет и возвращает новый список. */
    fun remove(link: String, deviceId: String, id: String): DeviceList = ask(link, deviceId, id)

    private fun ask(link: String, deviceId: String, remove: String?): DeviceList {
        val request = JSONObject().put("subscription", token(link)).put("hwid", deviceId).putOpt("remove", remove)
        val http = URL(ADDRESS).openConnection() as HttpsURLConnection
        try {
            Certificates.factory?.let { http.sslSocketFactory = it }
            http.connectTimeout = 12_000
            http.readTimeout = 20_000
            http.instanceFollowRedirects = false
            http.requestMethod = "POST"
            http.doOutput = true
            http.setRequestProperty("Content-Type", "application/json")
            http.outputStream.use { it.write(request.toString().toByteArray()) }
            when (http.responseCode) {
                200 -> return read(JSONObject(http.inputStream.bufferedReader().use { it.readText() }))
                404, 405 -> throw Missing()
                403 -> throw Problem(tr("Обновите подписку и попробуйте ещё раз.", "Refresh the subscription and try again."))
                else -> throw Problem(tr("Кабинет не ответил. Попробуйте позже.", "The account server did not answer. Try again later."))
            }
        } catch (_: IOException) {
            throw Problem(tr("Нет связи с личным кабинетом. Проверьте интернет.", "Can't reach the account server. Check your internet."))
        } finally {
            http.disconnect()
        }
    }

    internal fun token(link: String): String = link.substringBefore('?').substringBefore('#').trimEnd('/').substringAfterLast('/')

    internal fun read(json: JSONObject) = DeviceList(
        json.optJSONArray("devices")?.objects().orEmpty().map {
            Device(it.optString("id"), it.optString("name").ifEmpty { tr("Устройство", "Device") }, it.optString("system"), it.optBoolean("current"))
        }.sortedByDescending(Device::isThis),
        json.optInt("limit"),
    )
}
