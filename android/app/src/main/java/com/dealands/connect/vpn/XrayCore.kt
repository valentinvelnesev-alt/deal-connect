package com.dealands.connect.vpn

import com.dealands.connect.BuildConfig
import com.dealands.connect.model.tr
import libXray.DialerController
import libXray.LibXray
import org.json.JSONArray
import org.json.JSONObject

/** Тонкая обёртка над официальной библиотекой Xray: один вход, JSON туда и обратно. */
object XrayCore {
    /** [forPeople] — текст можно показать на экране, иначе это ответ ядра, он идёт только в журнал. */
    class Failure(message: String, val forPeople: Boolean = true) : Exception(message)

    private var ready = false

    /**
     * Один раз на процесс, до первого запуска. Пробный пустой запуск включает учёт соединений:
     * библиотека разрешает это только тогда, когда ещё никто не соединяется.
     */
    fun prepare(controller: DialerController) {
        if (ready) return
        LibXray.registerDialerController(controller)
        run(json(
            "log" to json("loglevel" to "none"),
            "outbounds" to JSONArray(listOf(json("protocol" to "freedom"))),
            "env" to json(XrayConfig.CONNTRACK to "true"),
        ))
        stop()
        ready = true
    }

    fun call(method: String, payload: JSONObject = JSONObject()): JSONObject? {
        val request = json("apiVersion" to BuildConfig.CORE_API, "method" to method, "payload" to payload)
        val answer = JSONObject(LibXray.invoke(request.toString()))
        if (!answer.optBoolean("success")) throw Failure(answer.optString("error").ifEmpty { "core error" }, forPeople = false)
        return answer.optJSONObject("data")
    }

    fun run(config: JSONObject) { call("runXray", json("xrayJson" to config.toString())) }

    fun stop() { runCatching { call("stopXray") } }

    /** Сеть сменилась: старые соединения уже мертвы, просим ядро сразу открыть новые. */
    fun resetConnections() { runCatching { call("resetConnections") } }

    /** Разбор ссылки сервера самим ядром: поддерживается всё, что умеет Xray. */
    fun outbound(link: String): JSONObject {
        val data = runCatching { call("convertShareLinksToXrayJson", json("text" to link)) }.getOrNull()
        return data?.optJSONArray("outbounds")?.optJSONObject(0) ?: throw Failure(tr("Этот сервер не поддерживается. Выберите другой.", "This server is not supported. Choose another."))
    }

    /** Открывает страницу проверки через сервер. Отвечает хотя бы один — сервер живой. */
    fun answers(config: JSONObject, url: String, seconds: Int): Boolean {
        val outbounds = config.getJSONArray("outbounds")
        val servers = XrayConfig.servers(config).take(5)
        if (servers.isEmpty()) return true
        servers.forEachIndexed { index, server -> if (server.optString("tag").isEmpty()) server.put("tag", "server-$index") }
        val text = json("outbounds" to outbounds).toString()
        val configs = JSONArray(servers.map { json("xrayJson" to text, "outboundTag" to it.getString("tag")) })
        val data = call("pingBatch", json("configs" to configs, "timeout" to seconds, "url" to url))
        return data.toString().contains("\"success\":true")
    }
}
