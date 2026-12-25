package com.dealands.connect.vpn

import java.net.InetAddress
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object Resolver {
    /** Адреса доменов через обычный DNS телефона, все сразу. Ненайденные получают пустой список. */
    fun find(hosts: List<String>, seconds: Long = 5): Map<String, List<String>> {
        if (hosts.isEmpty()) return emptyMap()
        val pool = Executors.newFixedThreadPool(hosts.size.coerceAtMost(8))
        try {
            val tasks = hosts.map { host -> Callable { InetAddress.getAllByName(host).mapNotNull { it.hostAddress } } }
            val answers = pool.invokeAll(tasks, seconds, TimeUnit.SECONDS)
            return hosts.zip(answers) { host, answer -> host to runCatching { answer.get() }.getOrDefault(emptyList()) }.toMap()
        } finally {
            pool.shutdownNow()
        }
    }
}
