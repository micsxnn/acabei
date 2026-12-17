package com.micaelsan.acabei

import com.micaelsan.acabei.data.GithubAsset
import com.micaelsan.acabei.data.GithubRelease
import com.micaelsan.acabei.data.UpdateCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {
    @Test
    fun compares_versions_by_name_not_by_code() {
        assertTrue(UpdateCheck.isVersionNewer("1.3.0", "1.2.1"))
        assertTrue(UpdateCheck.isVersionNewer("v1.2.2", "1.2.1"))
        assertTrue(UpdateCheck.isVersionNewer("1.10.0", "1.9.0"))
        assertTrue(UpdateCheck.isVersionNewer("2.0", "1.9.9"))
        assertFalse(UpdateCheck.isVersionNewer("1.2.1", "1.2.1"))
        assertFalse(UpdateCheck.isVersionNewer("1.2.0", "1.2.1"))
        assertFalse(UpdateCheck.isVersionNewer("v1.2.1", "v1.2.1"))
    }

    @Test
    fun rejects_junk_versions() {
        assertFalse(UpdateCheck.isVersionNewer(null, "1.2.1"))
        assertFalse(UpdateCheck.isVersionNewer("banana", "1.2.1"))
        assertFalse(UpdateCheck.isVersionNewer("1.2.1", null))
    }

    @Test
    fun derives_a_stable_code_from_the_name() {
        assertEquals(10201, UpdateCheck.versionCodeOf("1.2.1"))
        assertEquals(10200, UpdateCheck.versionCodeOf("v1.2.0"))
        assertEquals(20000, UpdateCheck.versionCodeOf("2.0.0"))
    }

    @Test
    fun extracts_bullet_notes_from_release_body() {
        val body = """
            **O aviso chega em qualquer rede.**

            ## Acesso de fora
            - O hub pede ao roteador para abrir a porta
            - O app tenta **rede local → público → IPv6**

            ## Detalhes
            - Trava de força bruta
            - Painel atualizado
            - Nota cinco
            - Nota seis (deve cortar aqui em cinco)
        """.trimIndent()
        val notes = UpdateCheck.notes(body)
        assertEquals(
            listOf(
                "O hub pede ao roteador para abrir a porta",
                "O app tenta rede local → público → IPv6",
                "Trava de força bruta",
                "Painel atualizado",
                "Nota cinco",
            ),
            notes,
        )
    }

    @Test
    fun empty_notes_when_body_has_no_bullets() {
        assertTrue(UpdateCheck.notes(null).isEmpty())
        assertTrue(UpdateCheck.notes("apenas um parágrafo").isEmpty())
    }

    @Test
    fun maps_a_github_release_to_update_info() {
        val release = GithubRelease(
            tagName = "v1.3.0",
            htmlUrl = "https://github.com/micsxnn/acabei/releases/tag/v1.3.0",
            publishedAt = "2026-12-20T12:00:00Z",
            body = "- Uma nota",
            assets = listOf(
                GithubAsset(name = "source.zip", browserDownloadUrl = "https://github.com/micsxnn/acabei/releases/download/v1.3.0/source.zip"),
                GithubAsset(name = "Acabei_v_1.3.0.apk", browserDownloadUrl = "https://github.com/micsxnn/acabei/releases/download/v1.3.0/Acabei_v_1.3.0.apk"),
            ),
        )
        val info = UpdateCheck.toUpdateInfo(release)!!
        assertEquals("1.3.0", info.version)
        assertEquals(10300, info.versionCode)
        assertEquals(listOf("Uma nota"), info.notes)
        assertEquals(
            "https://github.com/micsxnn/acabei/releases/download/v1.3.0/Acabei_v_1.3.0.apk",
            info.url,
        )
        assertEquals("2026-12-20T12:00:00Z", info.publishedAt)
    }

    @Test
    fun picks_versioned_apk_over_legacy_name_and_falls_back_to_any_apk() {
        val both = GithubRelease(
            tagName = "v1.3.2",
            htmlUrl = "https://github.com/micsxnn/acabei/releases/tag/v1.3.2",
            assets = listOf(
                GithubAsset(name = "app-release.apk", browserDownloadUrl = "https://github.com/micsxnn/acabei/releases/download/v1.3.2/app-release.apk"),
                GithubAsset(name = "Acabei_v_1.3.2.apk", browserDownloadUrl = "https://github.com/micsxnn/acabei/releases/download/v1.3.2/Acabei_v_1.3.2.apk"),
            ),
        )
        assertEquals(
            "https://github.com/micsxnn/acabei/releases/download/v1.3.2/Acabei_v_1.3.2.apk",
            UpdateCheck.toUpdateInfo(both)?.url,
        )
        val legacy = GithubRelease(
            tagName = "v1.2.5",
            htmlUrl = "https://github.com/micsxnn/acabei/releases/tag/v1.2.5",
            assets = listOf(
                GithubAsset(name = "app-release.apk", browserDownloadUrl = "https://github.com/micsxnn/acabei/releases/download/v1.2.5/app-release.apk"),
            ),
        )
        assertEquals(
            "https://github.com/micsxnn/acabei/releases/download/v1.2.5/app-release.apk",
            UpdateCheck.toUpdateInfo(legacy)?.url,
        )
    }

    @Test
    fun falls_back_to_release_page_when_there_is_no_apk_asset() {
        val release = GithubRelease(
            tagName = "v1.3.0",
            htmlUrl = "https://github.com/micsxnn/acabei/releases/tag/v1.3.0",
            assets = emptyList(),
        )
        val info = UpdateCheck.toUpdateInfo(release)!!
        assertEquals("https://github.com/micsxnn/acabei/releases/tag/v1.3.0", info.url)
    }

    @Test
    fun rejects_a_release_without_version_or_url() {
        assertNull(UpdateCheck.toUpdateInfo(GithubRelease(tagName = "banana")))
        assertNull(UpdateCheck.toUpdateInfo(GithubRelease(tagName = "v1.3.0")))
    }
}
