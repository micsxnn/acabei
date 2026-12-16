package com.micaelsan.acabei.ui.home

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micaelsan.acabei.data.AcabeiEvent
import com.micaelsan.acabei.data.AcabeiRepository
import com.micaelsan.acabei.data.AcabeiSettings
import com.micaelsan.acabei.data.AgentPresence
import com.micaelsan.acabei.data.ChatMessage
import com.micaelsan.acabei.data.UpdateInfo
import com.micaelsan.acabei.data.ConnectionState
import com.micaelsan.acabei.data.EventKind
import com.micaelsan.acabei.notifications.NotificationHelper
import com.micaelsan.acabei.ui.components.BrandMark
import com.micaelsan.acabei.ui.components.ConnectionOrb
import com.micaelsan.acabei.ui.components.EventCard
import com.micaelsan.acabei.ui.components.Reveal
import com.micaelsan.acabei.ui.components.StatusPill
import com.micaelsan.acabei.ui.dayLabel
import com.micaelsan.acabei.util.AcabeiUrls
import java.time.Instant
import kotlinx.coroutines.launch

private enum class FeedFilter(val label: String) {
    All("Tudo"),
    Done("Concluído"),
    Attention("Atenção"),
}

private sealed class FeedRow {
    data class Day(val label: String) : FeedRow()
    data class Entry(val event: AcabeiEvent) : FeedRow()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    repository: AcabeiRepository,
    onOpenSettings: () -> Unit,
    onOpenEvent: (String) -> Unit,
    onOpenChat: () -> Unit,
) {
    val context = LocalContext.current
    val events by repository.events.collectAsStateWithLifecycle()
    val connection by repository.connection.collectAsStateWithLifecycle()
    val settings by repository.settings.collectAsStateWithLifecycle()
    val messages by repository.messages.collectAsStateWithLifecycle()
    val agent by repository.agent.collectAsStateWithLifecycle()
    val chatSupported by repository.chatSupported.collectAsStateWithLifecycle()
    val chatSeenAt by repository.chatSeenAt.collectAsStateWithLifecycle()
    val update by repository.update.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var filter by rememberSaveable { mutableStateOf(FeedFilter.All) }
    var refreshing by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var notificationsGranted by remember { mutableStateOf(hasNotificationPermission(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationsGranted = granted
        if (!granted) {
            scope.launch { snackbar.showSnackbar("Sem essa permissão o aviso não aparece na tela.") }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notificationsGranted = hasNotificationPermission(context)
    }

    val unread = events.count { it.readAt == null }
    val unreadChat = messages.count { message ->
        val createdAt = message.reply?.createdAt ?: return@count false
        runCatching { Instant.parse(createdAt).toEpochMilli() }.getOrDefault(0) > chatSeenAt
    }
    val filtered = when (filter) {
        FeedFilter.All -> events
        FeedFilter.Done -> events.filter { it.kind == EventKind.Done }
        FeedFilter.Attention -> events.filter { it.kind == EventKind.Attention }
    }
    val rows = buildRows(filtered)

    fun sendTest(kind: EventKind) {
        scope.launch {
            runCatching { repository.sendTest(kind) }
                .onFailure { snackbar.showSnackbar("Não consegui falar com o hub.") }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    runCatching { repository.refresh() }
                        .onFailure { snackbar.showSnackbar("Hub fora de alcance. Tentando de novo em instantes.") }
                    refreshing = false
                }
            },
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "header") {
                    Reveal {
                        HomeHeader(
                            connection = connection,
                            onOpenSettings = onOpenSettings,
                        )
                    }
                }
                item(key = "hero") {
                    Reveal(delayMillis = 45) {
                        HeroCard(
                            unread = unread,
                            connection = connection,
                            settings = settings,
                        )
                    }
                }
                if (chatSupported) {
                    item(key = "chat") {
                        Reveal(delayMillis = 70) {
                            ChatCard(
                                messages = messages,
                                agent = agent,
                                unread = unreadChat,
                                onClick = onOpenChat,
                            )
                        }
                    }
                }
                update?.let { available ->
                    item(key = "update") {
                        Reveal(delayMillis = 85) {
                            UpdateCard(update = available)
                        }
                    }
                }
                item(key = "permission") {
                    AnimatedVisibility(
                        visible = !notificationsGranted,
                        enter = fadeIn(tween(200)) +
                            expandVertically(tween(260), expandFrom = Alignment.Top),
                        exit = fadeOut(tween(140)) +
                            shrinkVertically(tween(220), shrinkTowards = Alignment.Top),
                    ) {
                        PermissionCard(
                            onGrant = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    onOpenSettings()
                                }
                            },
                        )
                    }
                }
                if (connection is ConnectionState.Error) {
                    item(key = "connection-error") {
                        Reveal {
                            ErrorCard(
                                message = (connection as ConnectionState.Error).message,
                                onOpenSettings = onOpenSettings,
                            )
                        }
                    }
                }
                item(key = "filters") {
                    Reveal(delayMillis = 90) {
                        FilterRow(
                            selected = filter,
                            events = events,
                            onSelect = { filter = it },
                            onClear = { showClearDialog = true },
                        )
                    }
                }

                if (rows.isEmpty()) {
                    item(key = "empty") {
                        Reveal(delayMillis = 120) {
                            EmptyState(
                                filter = filter,
                                onSendTest = { sendTest(EventKind.Done) },
                                onOpenSettings = onOpenSettings,
                            )
                        }
                    }
                } else {
                    rows.forEach { row ->
                        when (row) {
                            is FeedRow.Day -> item(key = "day-${row.label}") {
                                Text(
                                    text = row.label.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 6.dp, top = 10.dp),
                                )
                            }
                            is FeedRow.Entry -> item(
                                key = row.event.id,
                                contentType = "event",
                            ) {
                                EventCard(
                                    event = row.event,
                                    onClick = {
                                        repository.markRead(row.event.id)
                                        onOpenEvent(row.event.id)
                                    },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }
                }
                item(key = "bottom") { Spacer(Modifier.height(20.dp)) }
            }
        }

        if (showClearDialog) {
            AlertDialog(
                onDismissRequest = { showClearDialog = false },
                title = { Text("Limpar notificações?") },
                text = {
                    Text(
                        "Apaga o histórico deste celular e do hub. As notificações já " +
                            "exibidas no Android também desaparecem. O agente não é afetado.",
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showClearDialog = false
                            val toCancel = events
                            scope.launch {
                                runCatching { repository.clearHistory() }
                                    .onSuccess {
                                        NotificationHelper.cancelEvents(context, toCancel)
                                        snackbar.showSnackbar("Histórico limpo.")
                                    }
                                    .onFailure {
                                        snackbar.showSnackbar("O hub não respondeu; nada foi apagado.")
                                    }
                            }
                        },
                    ) { Text("Limpar") }
                },
                dismissButton = {
                    TextButton(onClick = { showClearDialog = false }) { Text("Cancelar") }
                },
            )
        }
    }
}

@Composable
private fun HomeHeader(
    connection: ConnectionState,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BrandMark(size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "Acabei",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "sinal de vida",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        StatusPill(connection)
        Spacer(Modifier.width(4.dp))
        IconButton(onClick = onOpenSettings) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = "Ajustes",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HeroCard(
    unread: Int,
    connection: ConnectionState,
    settings: AcabeiSettings?,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "SEU AGENTE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                AnimatedContent(
                    targetState = unread,
                    transitionSpec = {
                        (slideInVertically { it / 2 } + fadeIn()) togetherWith
                            (slideOutVertically { -it / 2 } + fadeOut())
                    },
                    label = "unread-count",
                ) { count ->
                    Column {
                        Text(
                            text = if (count > 0) "$count" else "Em dia",
                            style = if (count > 0) {
                                MaterialTheme.typography.displayMedium
                            } else {
                                MaterialTheme.typography.headlineLarge
                            },
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (count > 0) {
                                if (count == 1) "aviso esperando você" else "avisos esperando você"
                            } else {
                                "nada esperando por você"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .background(
                                when (connection) {
                                    is ConnectionState.Connected -> MaterialTheme.colorScheme.secondary
                                    is ConnectionState.Error -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                CircleShape,
                            ),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = settings?.serverUrl
                            ?.takeIf { it.isNotBlank() }
                            ?.let { AcabeiUrls.hostLabel(it) }
                            ?: "configure o hub",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            ConnectionOrb(state = connection, orbSize = 112.dp)
        }
    }
}

@Composable
private fun ChatCard(
    messages: List<ChatMessage>,
    agent: AgentPresence?,
    unread: Int,
    onClick: () -> Unit,
) {
    val last = messages.lastOrNull()
    val preview = when {
        last?.reply?.text != null -> "Agente: ${last.reply?.text}"
        last != null -> "Você: ${last.text}"
        else -> "Peça um ajuste ou tire uma dúvida no meio da tarefa."
    }
    val working = agent?.online == true && agent?.active == true
    val online = agent?.online == true
    val agentLabel = when {
        working -> "trabalhando"
        !online -> "sem sinal"
        else -> "parado"
    }
    val shape = RoundedCornerShape(20.dp)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.ChatBubbleOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Conversa",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(8.dp))
                    if (unread > 0) {
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                            Text(
                                "$unread",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        agentLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (working) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.width(6.dp))
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun UpdateCard(update: UpdateInfo) {
    val context = LocalContext.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.28f)),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Atualização disponível",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    "Acabei ${update.version}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                )
                update.notes.firstOrNull()?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(update.url))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    shape = CircleShape,
                ) {
                    Text("Baixar e instalar")
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(onGrant: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.NotificationsActive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Deixe o aviso aparecer",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = "O Android ainda esconde as notificações do Acabei.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                )
            }
            TextButton(onClick = onGrant) {
                Text("Permitir")
            }
        }
    }
}

@Composable
private fun ErrorCard(message: String, onOpenSettings: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Não consegui entrar no hub",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                )
            }
            TextButton(onClick = onOpenSettings) {
                Text("Corrigir", color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterRow(
    selected: FeedFilter,
    events: List<AcabeiEvent>,
    onSelect: (FeedFilter) -> Unit,
    onClear: () -> Unit,
) {
    fun count(filter: FeedFilter): Int = when (filter) {
        FeedFilter.All -> events.size
        FeedFilter.Done -> events.count { it.kind == EventKind.Done }
        FeedFilter.Attention -> events.count { it.kind == EventKind.Attention }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FeedFilter.entries.forEach { filter ->
                FilterChip(
                    selected = selected == filter,
                    onClick = { onSelect(filter) },
                    label = {
                        Text(
                            text = "${filter.label} ${count(filter)}",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                    shape = CircleShape,
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected == filter,
                        borderColor = MaterialTheme.colorScheme.outlineVariant,
                        selectedBorderColor = Color.Transparent,
                    ),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                )
            }
        }
        TextButton(onClick = onClear, enabled = events.isNotEmpty()) {
            Icon(
                imageVector = Icons.Rounded.DeleteSweep,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text("Limpar")
        }
    }
}

@Composable
private fun EmptyState(
    filter: FeedFilter,
    onSendTest: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 36.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BrandMark(size = 76.dp)
        Spacer(Modifier.height(18.dp))
        Text(
            text = if (filter == FeedFilter.All) "Nada por aqui ainda" else "Nada neste filtro",
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "Quando o agente terminar algo, o aviso aparece aqui. Ou peça um teste agora.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp, start = 16.dp, end = 16.dp),
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onSendTest, shape = CircleShape) {
            Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Enviar um teste")
        }
        TextButton(onClick = onOpenSettings) {
            Text("Ajustar a conexão")
        }
    }
}

private fun buildRows(events: List<AcabeiEvent>): List<FeedRow> {
    val rows = mutableListOf<FeedRow>()
    var currentDay: String? = null
    for (event in events) {
        val day = dayLabel(event.createdAt)
        if (day != currentDay) {
            rows.add(FeedRow.Day(day))
            currentDay = day
        }
        rows.add(FeedRow.Entry(event))
    }
    return rows
}

private fun hasNotificationPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return PackageManager.PERMISSION_GRANTED ==
        androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        )
}
