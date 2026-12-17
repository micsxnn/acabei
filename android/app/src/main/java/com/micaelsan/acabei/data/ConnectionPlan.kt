package com.micaelsan.acabei.data

// Monta a fila de endereços para o WebSocket: LAN, endereço público do
// roteador, IPv6 anunciado pelo hub e IPv6 guardado no pareamento. O último
// caminho que funcionou vem primeiro; quem falhou há pouco vai para o fim.
object ConnectionPlan {
    fun candidates(
        lanUrl: String,
        publicUrl: String,
        announcedIpv6Url: String?,
        storedIpv6Url: String = "",
        activeUrl: String? = null,
        failures: Map<String, Long> = emptyMap(),
    ): List<String> {
        val urls = mutableListOf<String>()
        fun add(raw: String?) {
            val clean = raw?.trim().orEmpty()
            if (clean.isNotEmpty() && clean !in urls) urls.add(clean)
        }
        add(lanUrl)
        add(publicUrl)
        add(announcedIpv6Url)
        add(storedIpv6Url)
        return urls.sortedWith(
            compareBy<String> { if (it == activeUrl) 0 else 1 }
                .thenBy { failures[it] ?: 0L },
        )
    }
}
