package com.dealands.connect.model

/** Придуманная подписка для скриншотов отладочной сборки. */
object Sample {
    fun subscription(kind: String): Subscription {
        val names = listOf("🇪🇺 Автовыбор" to 4, "🇩🇪 Германия" to 0, "🇳🇱 Нидерланды" to 0, "🇷🇺 Россия -> Германия" to 0, "🇫🇮 Финляндия" to 0,
            "🇷🇺 Россия | Youtube TG inst" to 0, "🇺🇸 США" to 2, "Вкл. при белых списках 👇🏼" to 0, "🇷🇺 LTE-ДОСТУП" to 4)
        val servers = names.mapIndexed { index, (name, choices) ->
            Server(name, choices, host = "s$index.example.com", port = 443, source = Source.Link(""))
        }
        val expired = kind == "expired"
        val now = System.currentTimeMillis()
        return Subscription(
            servers = if (expired) emptyList() else servers, notice = null,
            expires = if (kind == "forever") null else now + ((if (expired) -1.0 else 18.4) * Subscription.DAY).toLong(),
            used = 36_700_000_000, limit = if (kind == "limit") 100_000_000_000 else 0,
            support = null, updated = now, refreshHours = 12,
        )
    }

    val devices = DeviceList(listOf(
        Device("a", "Samsung Galaxy S24", "Android 15", true), Device("b", "iPhone 15 Pro", "iOS 18.1", false), Device("c", "MacBook Air", "macOS 15.0", false),
    ), 7)

    val update = Update(99, "1.2", listOf("Быстрее подключение", "Новые страны на орбите"), listOf("Faster connection", "New countries in orbit"), "", "")

    fun days(): List<Statistics.Day> = List(30) { index ->
        val part = (index * 7919 % 100) / 100.0 + 0.15
        Statistics.Day(System.currentTimeMillis() - (29 - index) * 86_400_000L, (part * 4_200_000_000).toLong(), (part * 390_000_000).toLong(), (part * 30_000).toLong())
    }

    fun pings(servers: List<Server>): Map<String, Ping> =
        servers.zip(listOf(31, 42, 48, 55, 39, 88, 134, 234)) { server, time -> server.id to Ping.Time(time) }.toMap()
}
