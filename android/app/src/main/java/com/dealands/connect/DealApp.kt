package com.dealands.connect

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context

class DealApp : Application() {
    override fun onCreate() {
        super.onCreate()
        context = this
    }

    companion object {
        /** Контекст приложения, а не экрана: живёт столько же, сколько процесс. */
        @SuppressLint("StaticFieldLeak")
        lateinit var context: Context
            private set

        /** Одна на процесс, поэтому поворот экрана ничего не сбрасывает. VPN-процесс её не создаёт. */
        val model by lazy { com.dealands.connect.model.AppModel(context) }
    }
}
