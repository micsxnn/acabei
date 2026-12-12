package com.micaelsan.acabei.ui

sealed interface AcabeiDeepLink {
    data class Event(val id: String) : AcabeiDeepLink
    data class Paired(val host: String) : AcabeiDeepLink
    data object Chat : AcabeiDeepLink
}

object Routes {
    const val HOME = "home"
    const val SETTINGS = "settings"
    const val ONBOARDING = "onboarding"
    const val SCAN = "scan"
    const val CHAT = "chat"
    const val EVENT = "event/{eventId}"

    fun event(id: String): String = "event/$id"
}
