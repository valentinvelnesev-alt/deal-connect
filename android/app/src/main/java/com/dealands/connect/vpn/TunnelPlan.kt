package com.dealands.connect.vpn

import android.content.Context
import android.util.AtomicFile
import com.dealands.connect.model.Options
import com.dealands.connect.model.Source
import com.dealands.connect.model.put
import org.json.JSONObject
import java.io.File

/**
 * То, что приложение передаёт VPN-сервису: какой сервер включить и с какими настройками.
 * Лежит в файле: по нему же система сама поднимает VPN после перезагрузки или нехватки памяти.
 */
data class TunnelPlan(val name: String, val source: Source, val options: Options) {
    fun save(context: Context) =
        file(context).put(JSONObject().put("name", name).put("source", source.toJson()).put("options", options.toJson()).toString())

    companion object {
        private fun file(context: Context) = AtomicFile(File(context.filesDir, "plan.json"))

        fun load(context: Context): TunnelPlan? = runCatching {
            val json = JSONObject(file(context).readFully().toString(Charsets.UTF_8))
            // В плане версии 1.0 была только отметка «российские сайты без VPN».
            val options = json.optJSONObject("options")?.let(Options::fromJson) ?: Options(routing = json.optBoolean("russiaDirect"))
            TunnelPlan(json.getString("name"), Source.fromJson(json.getJSONObject("source")), options)
        }.getOrNull()

        /** Обновляет сохранённый план. Если VPN ещё ни разу не включали, плана нет и создавать его незачем. */
        fun refresh(context: Context, plan: TunnelPlan) { if (load(context).let { it != null && it != plan }) plan.save(context) }

        fun forget(context: Context) = file(context).delete()
    }
}

/** Отметка «VPN включён с такого-то времени»: приложение при открытии сразу рисует верное состояние. */
object SessionMark {
    private fun file(context: Context) = File(context.filesDir, "session")

    fun write(context: Context, since: Long?) {
        if (since == null) file(context).delete() else file(context).writeText(since.toString())
    }

    fun read(context: Context): Long? = runCatching { file(context).readText().toLong() }.getOrNull()
        ?.takeIf { it <= android.os.SystemClock.elapsedRealtime() }
}
