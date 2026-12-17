package com.micaelsan.acabei.data

import com.micaelsan.acabei.util.Pairing

sealed interface PairingResult {
    data class Connected(val endpoint: String) : PairingResult
    data class Failure(val message: String) : PairingResult
}

object PairingCheck {
    // mesma ordem do WebSocket: LAN, endereço público do roteador, IPv6
    fun endpoints(pairing: Pairing): List<String> = listOfNotNull(
        pairing.serverUrl,
        pairing.publicUrl?.trim()?.takeIf { it.isNotEmpty() && it != pairing.serverUrl },
        pairing.ipv6Url?.trim()?.takeIf {
            it.isNotEmpty() && it != pairing.serverUrl && it != pairing.publicUrl
        },
    ).distinct()

    fun failureMessage(error: Throwable?): String = when {
        error is HubHttpException && (error.status == 401 || error.status == 403) ->
            "O hub recusou o token. Gere um QR novo no painel."
        error is HubHttpException -> "O hub respondeu erro ${error.status}. Tente de novo."
        else -> "Não consegui conectar ao hub. Confira se o hub está no ar e se o celular alcança a rede de casa (Wi-Fi, IPv6 ou acesso de fora)."
    }
}
