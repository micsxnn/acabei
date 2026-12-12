package com.micaelsan.acabei.ui.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micaelsan.acabei.data.AcabeiRepository
import com.micaelsan.acabei.data.EventKind
import com.micaelsan.acabei.ui.components.LabelValue
import com.micaelsan.acabei.ui.components.Reveal
import com.micaelsan.acabei.ui.components.SectionCard
import com.micaelsan.acabei.ui.fullTime
import com.micaelsan.acabei.ui.relativeTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventDetailScreen(
    repository: AcabeiRepository,
    eventId: String,
    onBack: () -> Unit,
) {
    val events by repository.events.collectAsStateWithLifecycle()
    val event = events.firstOrNull { it.id == eventId }
    val context = LocalContext.current

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { },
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
        if (event == null) {
            Column(
                modifier = Modifier
                    .padding(padding)
                    .padding(24.dp),
            ) {
                Reveal {
                    Column {
                        Text("Aviso não encontrado", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "Ele pode ter saído do histórico. Puxe para atualizar no início.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
            return@Scaffold
        }

        val attention = event.kind == EventKind.Attention
        val accent = if (attention) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary

        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
        ) {
            Reveal {
            Surface(
                shape = CircleShape,
                color = accent.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (attention) Icons.Rounded.PriorityHigh else Icons.Rounded.Check,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (attention) "Preciso de atenção" else "Tarefa concluída",
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                    )
                }
            }
            }
            Spacer(Modifier.height(18.dp))
            Reveal(delayMillis = 45) {
                Column {
                    Text(
                        text = event.title,
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "${relativeTime(event.createdAt)} · ${fullTime(event.createdAt)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            if (event.message.isNotBlank()) {
                Spacer(Modifier.height(24.dp))
                Reveal(delayMillis = 90) {
                    SectionCard {
                        Text(
                            text = event.message,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Reveal(delayMillis = 130) {
            SectionCard {
                if (event.project.isNotBlank()) {
                    LabelValue("projeto", event.project)
                }
                if (event.source.isNotBlank()) {
                    LabelValue("origem", event.source)
                }
                LabelValue("recebido", fullTime(event.createdAt))
                LabelValue(
                    "status",
                    if (event.readAt == null) "não lido" else "lido",
                )
            }
            }

            Spacer(Modifier.height(24.dp))
            Reveal(delayMillis = 170) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (event.readAt == null) {
                    Button(
                        onClick = { repository.markRead(event.id) },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Marcar como lido")
                    }
                }
                OutlinedButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val text = buildString {
                            appendLine(event.title)
                            if (event.message.isNotBlank()) appendLine()
                            if (event.message.isNotBlank()) appendLine(event.message)
                            appendLine()
                            append("${event.project.ifBlank { "Acabei" }} · ${fullTime(event.createdAt)}")
                        }
                        clipboard.setPrimaryClip(ClipData.newPlainText("Acabei", text))
                        Toast.makeText(context, "Aviso copiado", Toast.LENGTH_SHORT).show()
                    },
                    shape = CircleShape,
                    modifier = if (event.readAt == null) Modifier else Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Copiar")
                }
            }
            }
            Spacer(Modifier.height(10.dp))
            Reveal(delayMillis = 210) {
                Text(
                    text = if (attention) {
                        "Responda no seu agente para destravar o trabalho."
                    } else {
                        "Nada para fazer. O resultado já está no agente."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Normal,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                )
            }
        }
    }
}
