package com.micaelsan.acabei.util

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

data class Pairing(
    val host: String,
    val port: Int,
    val token: String,
    val publicUrl: String? = null,
    val ipv6Url: String? = null,
) {
    val serverUrl: String get() = "http://$host:$port"
}

object AcabeiUrls {
    const val DEFAULT_PORT = 4747

    fun parsePairing(raw: String?): Pairing? {
        if (raw.isNullOrBlank()) return null
        val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals("acabei", ignoreCase = true)) return null
        if (!uri.host.equals("pair", ignoreCase = true)) return null

        val params = parseQuery(uri.rawQuery)
        val host = params["host"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val token = params["token"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val port = params["port"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: DEFAULT_PORT
        val publicUrl = endpointFrom(params["publicHost"], params["publicPort"])
        val ipv6Url = params["ipv6"]
            ?.split(',')
            ?.map { it.trim() }
            ?.firstOrNull { it.contains(':') && !it.contains(' ') }
            ?.let { "http://[$it]:$port" }
        return Pairing(host = host, port = port, token = token, publicUrl = publicUrl, ipv6Url = ipv6Url)
    }

    private fun endpointFrom(host: String?, portParam: String?): String? {
        val cleanHost = host?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val port = portParam?.toIntOrNull()?.takeIf { it in 1..65535 } ?: DEFAULT_PORT
        return "http://$cleanHost:$port"
    }

    fun normalizeServerUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        if (uri.scheme != "http" && uri.scheme != "https") return null
        val host = uri.host?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val port = if (uri.port > 0) uri.port else DEFAULT_PORT
        return "${uri.scheme}://$host:$port"
    }

    fun websocketUrl(serverUrl: String, token: String): String {
        val base = normalizeServerUrl(serverUrl) ?: serverUrl.trimEnd('/')
        val scheme = if (base.startsWith("https://")) "wss" else "ws"
        val host = base.removePrefix("http://").removePrefix("https://")
        return "$scheme://$host/ws?token=${encode(token)}"
    }

    fun browserUrl(serverUrl: String, token: String): String {
        val base = normalizeServerUrl(serverUrl) ?: serverUrl.trimEnd('/')
        return "$base/#token=${encode(token)}"
    }

    fun hostLabel(serverUrl: String): String {
        return serverUrl
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    private fun decode(value: String): String =
        URLDecoder.decode(value, "UTF-8")

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split('&').mapNotNull { part ->
            val index = part.indexOf('=')
            if (index <= 0) return@mapNotNull null
            val key = decode(part.substring(0, index))
            val value = decode(part.substring(index + 1))
            key to value
        }.toMap()
    }
}
