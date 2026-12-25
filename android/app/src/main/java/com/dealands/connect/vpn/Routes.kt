package com.dealands.connect.vpn

/** Маршруты туннеля: весь интернет, кроме домашней сети. Принтеры, телевизоры и роутер остаются доступны. */
object Routes {
    val privateV4 = listOf(
        "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12", "192.168.0.0/16", "224.0.0.0/3",
    )
    val privateV6 = listOf("::1/128", "fc00::/7", "fe80::/10", "ff00::/8")

    /** Все адреса IPv4 за вычетом [excluded]. Готового исключения маршрутов до Android 13 нет, поэтому считаем сами. */
    fun publicV4(excluded: List<String> = privateV4): List<Pair<String, Int>> {
        val blocks = excluded.map { text ->
            val (address, prefix) = text.split("/")
            address.split(".").fold(0L) { sum, part -> sum * 256 + part.toLong() } to prefix.toInt()
        }
        val result = mutableListOf<Pair<String, Int>>()
        fun split(start: Long, prefix: Int) {
            val end = start + (1L shl (32 - prefix))
            val inside = blocks.any { (from, size) -> from <= start && end <= from + (1L shl (32 - size)) }
            if (inside) return
            val touches = blocks.any { (from, size) -> from < end && start < from + (1L shl (32 - size)) }
            if (!touches) {
                result += listOf(24, 16, 8, 0).joinToString(".") { (start shr it and 255).toString() } to prefix
                return
            }
            split(start, prefix + 1)
            split(start + (1L shl (31 - prefix)), prefix + 1)
        }
        split(0, 0)
        return result
    }
}
