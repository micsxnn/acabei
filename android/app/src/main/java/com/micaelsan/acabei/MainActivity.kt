package com.micaelsan.acabei

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.micaelsan.acabei.service.AcabeiService
import com.micaelsan.acabei.ui.AcabeiDeepLink
import com.micaelsan.acabei.ui.AcabeiRoot
import com.micaelsan.acabei.util.AcabeiIntents
import com.micaelsan.acabei.util.AcabeiUrls
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val deepLinks = MutableStateFlow<AcabeiDeepLink?>(null)
    private val repository by lazy { (application as AcabeiApp).repository }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            AcabeiRoot(
                repository = repository,
                deepLinks = deepLinks.filterNotNull(),
            )
        }
    }

    override fun onResume() {
        super.onResume()
        // voltar pro app também confere atualização: sem isso, com o processo
        // vivo em segundo plano, o card só apareceria forçando parada.
        // O throttle do repositório limita a 1 consulta bem-sucedida/hora
        // (falha tenta de novo em 5 min), então voltar várias vezes não
        // estoura o rate limit do GitHub sem token.
        lifecycleScope.launch {
            runCatching { repository.checkForUpdate() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val pairing = AcabeiUrls.parsePairing(intent?.data?.toString())
        if (pairing != null) {
            lifecycleScope.launch {
                val current = repository.settings.filterNotNull().first()
                repository.saveSettings(
                    current.copy(
                        serverUrl = pairing.serverUrl,
                        token = pairing.token,
                        publicUrl = pairing.publicUrl.orEmpty(),
                    ),
                )
                AcabeiService.start(this@MainActivity)
                deepLinks.value = AcabeiDeepLink.Paired(pairing.host)
            }
        } else if (intent?.getBooleanExtra(AcabeiIntents.EXTRA_OPEN_CHAT, false) == true) {
            deepLinks.value = AcabeiDeepLink.Chat
        } else {
            intent?.getStringExtra(AcabeiIntents.EXTRA_EVENT_ID)?.let { eventId ->
                deepLinks.value = AcabeiDeepLink.Event(eventId)
            }
        }
    }
}
