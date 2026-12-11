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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micaelsan.acabei.BuildConfig
import com.micaelsan.acabei.data.AcabeiRepository
import com.micaelsan.acabei.data.ConnectionState
import com.micaelsan.acabei.data.EventKind
import com.micaelsan.acabei.service.AcabeiService
import com.micaelsan.acabei.ui.components.SectionCard
import com.micaelsan.acabei.util.AcabeiUrls
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    repository: AcabeiRepository,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val settings by repository.settings.collectAsStateWithLifecycle()
    val connection by repository.connection.collectAsStateWithLifecycle()
    val current = settings
    if (current == null) {
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            Text("Carregando…", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }

    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var serverUrl by rememberSaveable(current.serverUrl) { mutableStateOf(current.serverUrl) }
    var token by rememberSaveable(current.token) { mutableStateOf(current.token) }
    var deviceName by rememberSaveable(current.deviceName) { mutableStateOf(current.deviceName) }
    var tokenVisible by rememberSaveable { mutableStateOf(false) }
    var notifyDone by rememberSaveable(current.notifyDone) { mutableStateOf(current.notifyDone) }
    var notifyAttention by rememberSaveable(current.notifyAttention) { mutableStateOf(current.notifyAttention) }
    var dynamicColor by rememberSaveable(current.dynamicColor) { mutableStateOf(current.dynamicColor) }
    var urlError by rememberSaveable { mutableStateOf(false) }
    var granted by remember { mutableStateOf(notificationsGranted(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted = it }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Text("Ajustes", style = MaterialTheme.typography.titleMedium)
                },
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
            SectionCard {
                Text("Hub", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "O endereço e o token que o painel mostrou em “Parear o celular”.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
                )
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it; urlError = false },
                    label = { Text("Endereço do hub") },
                    placeholder = { Text("192.168.3.14:4747") },
                    singleLine = true,
                    isError = urlError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("Token") },
                    singleLine = true,
                    visualTransformation = if (tokenVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { tokenVisible = !tokenVisible }) {
                            Icon(
                                imageVector = if (tokenVisible) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = if (tokenVisible) "Esconder token" else "Mostrar token",
                            )
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = deviceName,
                    onValueChange = { deviceName = it },
                    label = { Text("Nome deste celular") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (urlError) {
                    Text(
                        "Confira o endereço e o token.",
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
                            urlError = true
                            return@Button
                        }
                        scope.launch {
                            repository.saveSettings(
                                current.copy(
                                    serverUrl = normalized,
                                    token = token.trim(),
                                    deviceName = deviceName.trim(),
                                    notifyDone = notifyDone,
                                    notifyAttention = notifyAttention,
                                    dynamicColor = dynamicColor,
                                ),
                            )
                            AcabeiService.start(context)
                            snackbar.showSnackbar("Conexão salva.")
                        }
                    },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Salvar e conectar")
                }
                Spacer(Modifier.height(12.dp))
                ConnectionLine(connection)
            }

            SectionCard {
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
                    onCheckedChange = { notifyDone = it },
                )
                SettingSwitch(
                    title = "Preciso de atenção",
                    description = "Interrompe, vibra e abre o aviso.",
                    checked = notifyAttention,
                    onCheckedChange = { notifyAttention = it },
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
                SectionCard {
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
                        onCheckedChange = { dynamicColor = it },
                    )
                }
            }

            SectionCard {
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

            SectionCard {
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
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = {
                        repository.disconnect()
                        AcabeiService.stop(context)
                        scope.launch { snackbar.showSnackbar("Desconectado. O hub continua no ar.") }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Desconectar deste hub")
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
                    Text(
                        "Hub local, sem nuvem. O histórico fica neste celular e no seu Linux.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = {
                            val url = AcabeiUrls.browserUrl(
                                current.serverUrl,
                                current.token,
                            )
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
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
private fun ConnectionLine(connection: ConnectionState) {
    val color = when (connection) {
        is ConnectionState.Connected -> MaterialTheme.colorScheme.secondary
        is ConnectionState.Connecting -> MaterialTheme.colorScheme.primary
        is ConnectionState.Error -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val text = when (connection) {
        is ConnectionState.Connected -> "Conectado ao hub"
        is ConnectionState.Connecting -> "Conectando…"
        is ConnectionState.Error -> connection.message
        else -> "Sem conexão"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Box(
            Modifier
                .size(8.dp)
                .background(color, CircleShape),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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

private fun notificationsGranted(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
}
