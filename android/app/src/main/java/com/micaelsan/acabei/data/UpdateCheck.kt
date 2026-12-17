package com.micaelsan.acabei.data

// Checagem de atualização independente do hub: lê a release mais recente
// direto do GitHub e transforma no mesmo UpdateInfo que o hub entrega.
object UpdateCheck {
    // "v1.2.0" -> "1.2.0"; devolve null quando não parece uma versão
    fun cleanVersion(raw: String?): String? {
        val trimmed = raw?.trim()?.removePrefix("v")?.removePrefix("V") ?: return null
        return trimmed.takeIf { it.isNotEmpty() && it.first().isDigit() }
    }

    // comparação major.minor.patch: "1.10.0" > "1.9.0", sem depender de versionCode
    fun isVersionNewer(candidate: String?, current: String?): Boolean {
        val left = versionParts(candidate) ?: return false
        val right = versionParts(current) ?: return false
        val size = maxOf(left.size, right.size)
        for (index in 0 until size) {
            val a = left.getOrElse(index) { 0 }
            val b = right.getOrElse(index) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    // código estável derivado do nome — usado só como id da notificação
    fun versionCodeOf(version: String): Int {
        val parts = versionParts(version) ?: return 0
        return parts.getOrElse(0) { 0 } * 10000 +
            parts.getOrElse(1) { 0 } * 100 +
            parts.getOrElse(2) { 0 }
    }

    // notas da release: as linhas de bullet do corpo, sem o markdown
    fun notes(body: String?): List<String> {
        if (body.isNullOrBlank()) return emptyList()
        return body.lines()
            .map { it.trim() }
            .filter { it.startsWith("- ") }
            .map { line -> line.removePrefix("- ").replace("**", "").trim() }
            .filter { it.isNotEmpty() }
            .take(5)
    }

    fun toUpdateInfo(release: GithubRelease): UpdateInfo? {
        val version = cleanVersion(release.tagName) ?: return null
        // nome novo (Acabei_v_<versão>.apk) tem preferência; releases antigas
        // ainda têm app-release.apk e continuam funcionando
        val apkAssets = release.assets.filter {
            val name = it.name.orEmpty()
            name.endsWith(".apk", ignoreCase = true) && !it.browserDownloadUrl.isNullOrBlank()
        }
        val apk = apkAssets.firstOrNull { it.name?.startsWith("Acabei_v_", ignoreCase = true) == true }
            ?: apkAssets.firstOrNull()
        val url = apk?.browserDownloadUrl
            ?: release.htmlUrl
            ?: return null
        return UpdateInfo(
            version = version,
            versionCode = versionCodeOf(version),
            notes = notes(release.body),
            url = url,
            publishedAt = release.publishedAt,
        )
    }

    private fun versionParts(raw: String?): List<Int>? {
        val version = cleanVersion(raw) ?: return null
        return version.split('.')
            .map { part -> part.filter(Char::isDigit).toIntOrNull() ?: 0 }
    }
}
