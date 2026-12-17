package com.micaelsan.acabei.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micaelsan.acabei.BuildConfig
import com.micaelsan.acabei.data.AcabeiRepository
import com.micaelsan.acabei.data.AcabeiSettings
import com.micaelsan.acabei.data.ConnectionState
import com.micaelsan.acabei.data.EventKind
import com.micaelsan.acabei.service.AcabeiService
import com.micaelsan.acabei.ui.components.Reveal
import com.micaelsan.acabei.ui.components.SectionCard
import com.micaelsan.acabei.util.AcabeiUrls
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    repository: AcabeiRepository,
    onScan: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val settings by repository.settings.collectAsStateWithLifecycle()
    val connection by repository.connection.collectAsStateWithLifecycle()
    val remoteInfo by repository.remote.collectAsStateWithLifecycle()
    val update by repository.update.collectAsStateWithLifecycle()
    val availableUpdate = update
    val current = settings
    if (current == null) {
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            Text("Carregando…", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }

    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var notifyDone by rememberSaveable(current.notifyDone) { mutableStateOf(current.notifyDone) }
    var notifyAttention by rememberSaveable(current.notifyAttention) { mutableStateOf(current.notifyAttention) }
    var notifyReplies by rememberSaveable(current.notifyReplies) { mutableStateOf(current.notifyReplies) }
    var sound by rememberSaveable(current.sound) { mutableStateOf(current.sound) }
    var dynamicColor by rememberSaveable(current.dynamicColor) { mutableStateOf(current.dynamicColor) }
    var granted by remember { mutableStateOf(notificationsGranted(context)) }
    var cameraGranted by remember { mutableStateOf(hasCamera(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted = it }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { allowed ->
        cameraGranted = allowed
        if (allowed) {
            onScan()
        } else {
            Toast.makeText(context, "Libere a câmera para ler o QR.", Toast.LENGTH_SHORT).show()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        granted = notificationsGranted(context)
        cameraGranted = hasCamera(context)
    }

    fun persist(transform: (AcabeiSettings) -> AcabeiSettings) {
        scope.launch {
            repository.updateSettings(transform)
        }
    }

    fun startScan() {
        if (cameraGranted) onScan() else cameraLauncher.launch(Manifest.permission.CAMERA)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Ajustes", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            RevealSection(delayMillis = 0) {
                Text("Hub", style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = if (current.isConfigured) {
                        AcabeiUrls.hostLabel(current.serverUrl)
                    } else {
                        "Nenhum hub pareado"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(
                    "O pareamento é só por QR, direto do painel. Não há token para digitar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                )
                ConnectionLine(connection)
                RemoteAccessLine(remoteInfo)
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = { startScan() },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (current.isConfigured) "Escanear novo QR" else "Escanear QR do painel")
                }
                TextButton(
                    onClick = {
                        repository.disconnect()
                        AcabeiService.stop(context)
                        scope.launch { snackbar.showSnackbar("Desconectado. Escaneie o QR para voltar.") }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Desconectar deste hub")
                }
            }

            RevealSection(delayMillis = 55) {
                Text("Notificações", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Escolha o que interrompe você.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
                SettingSwitch(
                    title = "Tarefa concluída",
                    description = "Aviso discreto, sem heads-up.",
                    checked = notifyDone,
                    onCheckedChange = { value ->
                        notifyDone = value
                        persist { it.copy(notifyDone = value) }
                    },
                )
                SettingSwitch(
                    title = "Preciso de atenção",
                    description = "Interrompe, vibra e abre o aviso.",
                    checked = notifyAttention,
                    onCheckedChange = { value ->
                        notifyAttention = value
                        persist { it.copy(notifyAttention = value) }
                    },
                )
                SettingSwitch(
                    title = "Resposta do agente",
                    description = "Avisa quando chega uma resposta na Conversa.",
                    checked = notifyReplies,
                    onCheckedChange = { value ->
                        notifyReplies = value
                        persist { it.copy(notifyReplies = value) }
                    },
                )
                SettingSwitch(
                    title = "Som do Acabei",
                    description = "Usa os chimes personalizados de concluído, atenção e resposta.",
                    checked = sound,
                    onCheckedChange = { value ->
                        sound = value
                        persist { it.copy(sound = value) }
                    },
                )
                if (!granted) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Permitir notificações no Android")
                    }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                RevealSection(delayMillis = 110) {
                    Text("Aparência", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "A paleta da marca é o padrão. As cores do papel de parede são opcionais.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                    )
                    SettingSwitch(
                        title = "Cores do sistema",
                        description = "Material You usa a paleta do seu papel de parede.",
                        checked = dynamicColor,
                        onCheckedChange = { value ->
                            dynamicColor = value
                            persist { it.copy(dynamicColor = value) }
                        },
                    )
                }
            }

            RevealSection(delayMillis = 165) {
                Text("Testar", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "O aviso deve chegar aqui mesmo com o app em segundo plano.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            AcabeiService.start(context)
                            scope.launch {
                                runCatching { repository.sendTest(EventKind.Done) }
                                    .onFailure { snackbar.showSnackbar("Sem conexão com o hub.") }
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Concluído")
                    }
                    OutlinedButton(
                        onClick = {
                            AcabeiService.start(context)
                            scope.launch {
                                runCatching { repository.sendTest(EventKind.Attention) }
                                    .onFailure { snackbar.showSnackbar("Sem conexão com o hub.") }
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.PriorityHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Atenção")
                    }
                }
            }

            RevealSection(delayMillis = 220) {
                Text("Manter vivo", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Se o Android dormir com o app, o aviso pode atrasar. Libere o Acabei da otimização de bateria.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                )
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }.onFailure {
                            Toast.makeText(context, "Não consegui abrir os ajustes.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.BatterySaver, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Abrir ajustes de bateria")
                }
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "Acabei ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (availableUpdate != null) {
                        Text(
                            "Atualização ${availableUpdate.version} disponível",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        TextButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(availableUpdate.url))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) {
                            Text("Baixar e instalar")
                        }
                    }
                    Text(
                        "Hub no seu Linux, sem nuvem e sem serviço de terceiros — em casa ou fora dela, o caminho é direto. O histórico fica neste celular e no seu Linux.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = {
                            if (current.isConfigured) {
                                val url = AcabeiUrls.browserUrl(current.serverUrl, current.token)
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            }
                        },
                        enabled = current.isConfigured,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    ) {
                        Text("Abrir o painel no navegador")
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteAccessLine(remote: com.micaelsan.acabei.data.RemoteInfo?) {
    if (remote == null) return
    val hasV4 = remote.status == "active" && !remote.publicUrl.isNullOrBlank()
    val hasV6 = remote.ipv6.any { it.isNotBlank() }
    val text = when {
        hasV4 && hasV6 ->
            "Acesso de fora pronto: ${remote.publicUrl} e IPv6 direto — sem servidor nem terceiros."
        hasV4 ->
            "O roteador de casa abre o caminho: ${remote.publicUrl ?: "endereço público pronto"}. Funciona em 4G, no trabalho, em qualquer rede."
        hasV6 ->
            "Acesso de fora direto por IPv6, sem servidor nem terceiros. Funciona em 4G ou em outra rede com IPv6."
        remote.status == "searching" ->
            "Procurando o roteador para abrir o acesso de fora…"
        else -> remote.reason?.let { "Sem acesso de fora: $it" } ?: "Sem acesso de fora por enquanto."
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun ConnectionLine(connection: ConnectionState) {
    val color by animateColorAsState(
        targetValue = when (connection) {
            is ConnectionState.Connected -> MaterialTheme.colorScheme.secondary
            is ConnectionState.Connecting -> MaterialTheme.colorScheme.primary
            is ConnectionState.Error -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(320),
        label = "connection-color",
    )
    val text = when (connection) {
        is ConnectionState.Connected -> if (connection.remote) "Conectado · de fora da rede" else "Conectado ao hub · rede local"
        is ConnectionState.Connecting -> "Conectando…"
        is ConnectionState.Error -> connection.message
        else -> "Sem conexão"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(8.dp)
                .background(color, CircleShape),
        )
        Spacer(Modifier.width(8.dp))
        AnimatedContent(
            targetState = text,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "connection-text",
        ) { label ->
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun RevealSection(
    delayMillis: Int,
    content: @Composable ColumnScope.() -> Unit,
) {
    Reveal(delayMillis = delayMillis) {
        SectionCard { content() }
    }
}

private fun notificationsGranted(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
}

private fun hasCamera(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
}
