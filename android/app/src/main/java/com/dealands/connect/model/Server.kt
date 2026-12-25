package com.dealands.connect.model

import org.json.JSONObject

/** Откуда ядро берёт настройки сервера. */
sealed interface Source {
    /** Обычная ссылка сервера (vless://, trojan://, hysteria2:// и т. д.). */
    data class Link(val text: String) : Source

    /** Готовый JSON-конфиг Xray из подписки. */
    data class Config(val text: String) : Source

    fun toJson(): JSONObject = when (this) {
        is Link -> JSONObject().put("link", text)
        is Config -> JSONObject().put("config", text)
    }

    companion object {
        fun fromJson(json: JSONObject): Source =
            if (json.has("config")) Config(json.getString("config")) else Link(json.getString("link"))
    }
}

data class Server(
    val name: String,
    /** Из скольких серверов ядро само выбирает лучший. Ноль — это один обычный сервер. */
    val choices: Int = 0,
    val host: String,
    val port: Int,
    val source: Source,
) {
    /** Двухбуквенный код страны из флага в начале названия. */
    val country: String?
    val title: String

    init {
        val (code, rest) = splitFlag(name)
        country = code
        title = rest.replace("->", "→").ifEmpty { host }
    }

    /** Не меняется при обновлении подписки, поэтому выбранный сервер не сбивается. */
    val id: String = "$name|$host|$port"

    val flag: String?
        get() = country?.map { String(Character.toChars(it.code + FLAG_SHIFT)) }?.joinToString("")

    /** Пояснение под названием. Текст собирается на месте, поэтому меняется вместе с языком. */
    val detail: String?
        get() = when {
            choices < 2 -> null
            // Название уже говорит про автовыбор: второй раз не повторяем.
            title.contains("автовыбор", ignoreCase = true) || title.contains("auto", ignoreCase = true) -> "$choices ${Plural.servers(choices)}"
            else -> tr("Автовыбор из $choices", "Best of $choices")
        }

    /** Подпись среди серверов, например «Вкл. при белых списках 👇»: она поясняет строки ниже, подключиться к ней нельзя. */
    val isLabel: Boolean
        get() = country == null && (POINTER.containsMatchIn(title) || SWITCH_ON.containsMatchIn(title))

    /** Панель присылает такие строки вместо серверов, когда подписка закончилась или занят лимит устройств. */
    val isNotice: Boolean
        get() = host.isEmpty() || host == "0.0.0.0" || host == "127.0.0.1" || port <= 1

    fun toJson(): JSONObject = JSONObject().put("name", name).put("choices", choices)
        .put("host", host).put("port", port).put("source", source.toJson())

    companion object {
        private const val FLAG_SHIFT = 127_397
        private val FLAG_LETTERS = 0x1F1E6..0x1F1FF
        private const val DIVIDERS = " |-–—·"
        /** Палец или стрелка вниз в самом конце, с любым цветом кожи. */
        private val POINTER = Regex("(👇|⬇|🔽|↓)\uFE0F?(🏻|🏼|🏽|🏾|🏿)?\\s*$")
        private val SWITCH_ON = Regex("^вкл\\S*\\s+при\\s", RegexOption.IGNORE_CASE)

        fun fromJson(json: JSONObject) = Server(
            name = json.getString("name"),
            // До версии 1.2 здесь лежал готовый текст «Автовыбор из 5».
            choices = json.optInt("choices", json.optString("detail").filter(Char::isDigit).toIntOrNull() ?: 0),
            host = json.getString("host"),
            port = json.getInt("port"),
            source = Source.fromJson(json.getJSONObject("source")),
        )

        private fun splitFlag(name: String): Pair<String?, String> {
            val clean = name.trim()
            if (clean.length < 4) return null to clean
            val first = clean.codePointAt(0)
            val second = clean.codePointAt(2)
            if (first !in FLAG_LETTERS || second !in FLAG_LETTERS) return null to clean
            val code = "${(first - FLAG_SHIFT).toChar()}${(second - FLAG_SHIFT).toChar()}"
            return code to clean.substring(4).trim { it in DIVIDERS || it.isWhitespace() }
        }
    }
}
