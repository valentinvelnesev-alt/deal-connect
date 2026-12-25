package com.dealands.connect.model

import com.dealands.connect.BuildConfig
import org.json.JSONArray
import org.json.JSONObject

enum class ThemeChoice { System, Light, Dark }
enum class TextSize(val scale: Float) { Small(0.9f), Normal(1f), Large(1.15f) }
enum class PingMethod(val throughProxy: Boolean) { Tcp(false), Icmp(false), Get(true), Head(true) }
enum class AppsMode { All, Only, Except }
enum class LogLevel(val core: String) { None("none"), Error("error"), Warning("warning"), Info("info"), Debug("debug") }

/** Имя, которым приложение представляется серверу подписок. Панель понимает только знакомые ей имена. */
enum class Agent(val value: String) {
    Deal("Happ/3.0 DealConnect/${BuildConfig.VERSION_NAME}"), Happ("Happ/3.0"), V2rayNG("v2rayNG/1.10.0"), Own("")
}

/** Все настройки приложения. Значение неизменяемое: экран и VPN-сервис всегда видят их целиком. */
data class Options(
    val english: Boolean = false,
    val theme: ThemeChoice = ThemeChoice.System,
    val textSize: TextSize = TextSize.Normal,
    val pingMethod: PingMethod = PingMethod.Tcp,
    /** Секунды. */
    val pingTimeout: Int = 5,
    val testUrl: String = TEST_URL,
    val routing: Boolean = false,
    val profileId: String = RoutingProfile.RUSSIA,
    val profiles: List<RoutingProfile> = emptyList(),
    val appsMode: AppsMode = AppsMode.All,
    val apps: Set<String> = emptySet(),
    val statistics: Boolean = true,
    val logLevel: LogLevel = LogLevel.Error,
    /** Записывать адреса, которые открывают приложения. */
    val logAccess: Boolean = false,
    val agent: Agent = Agent.Deal,
    val ownAgent: String = "",
    val notifyDrop: Boolean = true,
    val notifyEnd: Boolean = true,
) {
    val allProfiles: List<RoutingProfile> get() = RoutingProfile.builtIn + profiles
    val profile: RoutingProfile? get() = if (routing) allProfiles.firstOrNull { it.id == profileId } else null
    val userAgent: String get() = if (agent == Agent.Own) ownAgent.ifBlank { Agent.Deal.value } else agent.value

    /** То, от чего зависит туннель: если изменилось, подключение нужно собрать заново. */
    fun tunnelPart(): List<Any?> = listOf(profile, appsMode, if (appsMode == AppsMode.All) null else apps, logLevel, logAccess)

    fun toJson(): JSONObject = JSONObject()
        .put("english", english).put("theme", theme.name).put("textSize", textSize.name)
        .put("pingMethod", pingMethod.name).put("pingTimeout", pingTimeout).put("testUrl", testUrl)
        .put("routing", routing).put("profileId", profileId).put("profiles", JSONArray(profiles.map(RoutingProfile::toJson)))
        .put("appsMode", appsMode.name).put("apps", JSONArray(apps.sorted()))
        .put("statistics", statistics).put("logLevel", logLevel.name).put("logAccess", logAccess)
        .put("agent", agent.name).put("ownAgent", ownAgent).put("notifyDrop", notifyDrop).put("notifyEnd", notifyEnd)

    companion object {
        const val TEST_URL = "https://www.gstatic.com/generate_204"
        val TIMEOUTS = 1..15

        /** Незнакомые и пропавшие поля получают обычные значения: настройки переживают обновления. */
        fun fromJson(json: JSONObject): Options {
            val usual = Options()
            return Options(
                english = json.optBoolean("english", usual.english),
                theme = json.pick("theme", usual.theme),
                textSize = json.pick("textSize", usual.textSize),
                pingMethod = json.pick("pingMethod", usual.pingMethod),
                pingTimeout = json.optInt("pingTimeout", usual.pingTimeout).coerceIn(TIMEOUTS),
                testUrl = json.optString("testUrl").ifEmpty { usual.testUrl },
                routing = json.optBoolean("routing", usual.routing),
                profileId = json.optString("profileId").ifEmpty { usual.profileId },
                profiles = json.optJSONArray("profiles")?.objects().orEmpty().mapNotNull(RoutingProfile::fromJson),
                appsMode = json.pick("appsMode", usual.appsMode),
                apps = json.optJSONArray("apps")?.strings().orEmpty().toSet(),
                statistics = json.optBoolean("statistics", usual.statistics),
                logLevel = json.pick("logLevel", usual.logLevel),
                logAccess = json.optBoolean("logAccess", usual.logAccess),
                agent = json.pick("agent", usual.agent),
                ownAgent = json.optString("ownAgent"),
                notifyDrop = json.optBoolean("notifyDrop", usual.notifyDrop),
                notifyEnd = json.optBoolean("notifyEnd", usual.notifyEnd),
            )
        }

        /** Адрес проверки: обычная страница http или https. */
        fun cleanUrl(text: String): String? {
            val value = text.trim().let { if ("://" in it) it else "https://$it" }
            val uri = runCatching { java.net.URI(value) }.getOrNull() ?: return null
            return value.takeIf { uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrEmpty() && uri.userInfo == null }
        }
    }
}

private inline fun <reified T : Enum<T>> JSONObject.pick(key: String, usual: T): T =
    enumValues<T>().firstOrNull { it.name == optString(key) } ?: usual

fun JSONArray.strings(): List<String> = (0 until length()).map { optString(it) }.filter(String::isNotEmpty)
