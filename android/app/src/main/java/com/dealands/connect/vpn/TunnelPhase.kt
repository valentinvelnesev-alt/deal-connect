package com.dealands.connect.vpn

import android.os.Bundle

sealed interface TunnelPhase {
    data object Off : TunnelPhase
    data object Connecting : TunnelPhase

    /** [since] — по часам, которые идут с включения телефона и не зависят от перевода времени. */
    data class On(val since: Long) : TunnelPhase
    data object Stopping : TunnelPhase

    val isOn get() = this is On
    val isActive get() = this is On || this is Connecting

    fun toBundle(problem: String?) = Bundle().apply {
        putInt("kind", when (this@TunnelPhase) { Off -> 0; Connecting -> 1; is On -> 2; Stopping -> 3 })
        if (this@TunnelPhase is On) putLong("since", since)
        putString("problem", problem)
    }

    companion object {
        fun from(bundle: Bundle): TunnelPhase = when (bundle.getInt("kind")) {
            1 -> Connecting
            2 -> On(bundle.getLong("since"))
            3 -> Stopping
            else -> Off
        }
    }
}

/** Байты в секунду. */
data class Speed(val down: Long = 0, val up: Long = 0)

/** Сообщения между экраном и VPN-сервисом, который живёт в своём процессе. */
object Wire {
    const val HELLO = 1
    const val BYE = 2
    const val STATE = 3
    const val SPEED = 4
    const val NOTIFY = 5
}
