package com.micaelsan.acabei.ui.onboarding

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micaelsan.acabei.BuildConfig
import com.micaelsan.acabei.data.AcabeiRepository
import com.micaelsan.acabei.data.AcabeiSettings
import com.micaelsan.acabei.service.AcabeiService
import com.micaelsan.acabei.ui.components.BrandMark
import com.micaelsan.acabei.ui.components.SectionCard
import com.micaelsan.acabei.util.AcabeiUrls
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
    repository: AcabeiRepository,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val settings by repository.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var serverUrl by rememberSaveable { mutableStateOf("") }
    var token by rememberSaveable { mutableStateOf("") }
    var pairLink by rememberSaveable { mutableStateOf("") }
    var tokenVisible by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
        ) {
            Spacer(Modifier.height(28.dp))
            BrandMark(size = 84.dp)
            Spacer(Modifier.height(20.dp))
            Text(
                text = "Acabei",
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "O fim da tarefa chega até você.",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Seu agente termina, pede atenção, e o aviso aparece no celular mesmo com a tela bloqueada — tudo na sua rede local, sem conta e sem nuvem.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(22.dp))
            StepRow(1, "Abra o hub no Linux", "Rode o Acabei Hub ou deixe o serviço ligado. O painel mostra o QR de pareamento.")
            StepRow(2, "Aponte a câmera", "O QR abre este app já configurado. Se preferir, cole o endereço e o token abaixo.")
            StepRow(3, "Deixe o app vivo", "Uma notificação permanente mantém a conexão. O Android pode pedir para liberar a bateria.")

            Spacer(Modifier.height(22.dp))
            SectionCard {
                Text("Conectar ao hub", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "No painel, o cartão “Parear o celular” tem o endereço e o token.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
                )
                OutlinedTextField(
                    value = pairLink,
                    onValueChange = { value ->
                        pairLink = value
                        val pairing = AcabeiUrls.parsePairing(value)
                        if (pairing != null) {
                            serverUrl = "${pairing.host}:${pairing.port}"
                            token = pairing.token
                            pairLink = ""
                        }
                    },
                    label = { Text("Colar link de pareamento (opcional)") },
                    placeholder = { Text("acabei://pair?host=…") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it; error = null },
                    label = { Text("Endereço do hub") },
                    placeholder = { Text("192.168.3.14:4747") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it; error = null },
                    label = { Text("Token") },
                    singleLine = true,
                    visualTransformation = if (tokenVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        TextButton(onClick = { tokenVisible = !tokenVisible }) {
                            Text(if (tokenVisible) "esconder" else "mostrar")
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(
                        text = error.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = {
                        val normalized = AcabeiUrls.normalizeServerUrl(serverUrl)
                        if (normalized == null || token.isBlank()) {
                            error = "Confira o endereço e o token do painel."
                            return@Button
                        }
                        scope.launch {
                            val current = settings ?: AcabeiSettings()
                            repository.saveSettings(
                                current.copy(
                                    serverUrl = normalized,
                                    token = token.trim(),
                                ),
                            )
                            AcabeiService.start(context)
                            onDone()
                        }
                    },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Conectar e começar")
                }
                TextButton(
                    onClick = {
                        val normalized = AcabeiUrls.normalizeServerUrl(serverUrl) ?: return@TextButton
                        val url = AcabeiUrls.browserUrl(normalized, token)
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Abrir o painel no navegador")
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                text = "Acabei ${BuildConfig.VERSION_NAME} · feito para a sua rede local",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun StepRow(number: Int, title: String, description: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        ) {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier.size(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "$number",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
