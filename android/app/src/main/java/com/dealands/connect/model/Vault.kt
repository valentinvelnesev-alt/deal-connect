package com.dealands.connect.model

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import android.util.AtomicFile
import com.dealands.connect.DealApp
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Данные приложения. Лежат в его закрытой папке и не попадают в резервные копии. */
object Vault {
    private val prefs: SharedPreferences by lazy { DealApp.context.getSharedPreferences("deal", Context.MODE_PRIVATE) }
    private val cache by lazy { AtomicFile(File(DealApp.context.filesDir, "subscription.json")) }

    var link: String? by text("link")
    var server: String? by text("server")
    var options: Options
        get() = prefs.getString("options", null)?.let { runCatching { Options.fromJson(JSONObject(it)) }.getOrNull() }
            // Настройки версии 1.0 лежали по отдельности.
            ?: Options(
                theme = ThemeChoice.entries.firstOrNull { it.name == prefs.getString("theme", null) } ?: ThemeChoice.System,
                routing = prefs.getBoolean("russia-direct", false),
            )
        set(value) = prefs.edit().putString("options", value.toJson().toString()).apply()
    var askedNotifications: Boolean
        get() = prefs.getBoolean("asked-notifications", false)
        set(value) = prefs.edit().putBoolean("asked-notifications", value).apply()

    var updateChecked: Long by number("update-checked")
    var updateLaterUntil: Long by number("update-later-until")
    var updateLater: Int
        get() = prefs.getInt("update-later", 0)
        set(value) = prefs.edit().putInt("update-later", value).apply()

    /** Не меняется после переустановки, чтобы не занимать новое место в лимите устройств. */
    val deviceId: String by lazy {
        @SuppressLint("HardwareIds")
        val android = Settings.Secure.getString(DealApp.context.contentResolver, Settings.Secure.ANDROID_ID)
        if (android.isNullOrEmpty()) prefs.getString("device", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("device", it).apply() }
        else UUID.nameUUIDFromBytes("deal-connect:$android".toByteArray()).toString()
    }

    fun loadCache(): Subscription? = runCatching {
        Subscription.fromJson(JSONObject(cache.readFully().toString(Charsets.UTF_8)))
    }.getOrNull()

    fun saveCache(value: Subscription?) = if (value == null) cache.delete() else cache.put(value.toJson().toString())

    private fun number(key: String) = object : kotlin.properties.ReadWriteProperty<Any?, Long> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = prefs.getLong(key, 0)
        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Long) = prefs.edit().putLong(key, value).apply()
    }

    private fun text(key: String) = object : kotlin.properties.ReadWriteProperty<Any?, String?> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = prefs.getString(key, null)
        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: String?) =
            prefs.edit().putString(key, value).apply()
    }
}

/** Запись целиком или никак: обрыв питания не оставит половину файла. */
fun AtomicFile.put(text: String) {
    val stream = startWrite()
    try {
        stream.write(text.toByteArray())
        finishWrite(stream)
    } catch (error: Exception) {
        failWrite(stream)
        throw error
    }
}
