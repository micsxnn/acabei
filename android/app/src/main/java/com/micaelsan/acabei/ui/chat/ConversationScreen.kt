package com.micaelsan.acabei.ui.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Reply
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micaelsan.acabei.data.AcabeiRepository
import com.micaelsan.acabei.data.AgentPresence
import com.micaelsan.acabei.data.ChatMessage
import com.micaelsan.acabei.data.ChatQuote
import com.micaelsan.acabei.data.MessageStatus
import com.micaelsan.acabei.data.Question
import com.micaelsan.acabei.data.QuestionAnswer
import com.micaelsan.acabei.data.QuestionMerge
import com.micaelsan.acabei.ui.clockTime
import com.micaelsan.acabei.notifications.NotificationHelper
import com.micaelsan.acabei.ui.components.Reveal
import com.micaelsan.acabei.ui.dayLabel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationScreen(
    repository: AcabeiRepository,
    onBack: () -> Unit,
) {
    val messages by repository.messages.collectAsStateWithLifecycle()
    val questions by repository.questions.collectAsStateWithLifecycle()
    val agent by repository.agent.collectAsStateWithLifecycle()
    val supported by repository.chatSupported.collectAsStateWithLifecycle()
    val pendingQuestion = remember(questions) { QuestionMerge.pending(questions).firstOrNull() }
    val thread = remember(messages, questions) { buildThread(messages, questions) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    var text by rememberSaveable { mutableStateOf("") }
    var quote by remember { mutableStateOf<ChatQuote?>(null) }
    var showClearDialog by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(messages, questions) {
        repository.markChatSeen()
        if (thread.isNotEmpty()) {
            delay(50)
            listState.animateScrollToItem(thread.lastIndex)
        }
    }

    fun answerOption(question: Question, index: Int) {
        scope.launch {
            runCatching { repository.answerQuestion(question.id, optionIndex = index, via = "app") }
                .onFailure { snackbar.showSnackbar("Não consegui responder. O hub está no ar?") }
        }
    }

    fun send() {
        val clean = text.trim()
        if (clean.isEmpty()) return
        text = ""
        val pending = pendingQuestion
        scope.launch {
            runCatching {
                if (pending != null) {
                    repository.answerQuestion(pending.id, text = clean, via = "app")
                } else {
                    repository.sendMessage(clean, quote)
                }
            }
                .onSuccess { if (pending == null) quote = null }
                .onFailure {
                    snackbar.showSnackbar(
                        if (pending != null) {
                            "Não consegui responder. O hub está no ar?"
                        } else {
                            "Não consegui enviar. O hub está no ar?"
                        },
                    )
                }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Conversa", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = agent?.project?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                                ?: "seu agente",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar")
                    }
                },
                actions = {
                    AgentPill(agent)
                    IconButton(
                        onClick = { showClearDialog = true },
                        enabled = messages.isNotEmpty() || questions.any { it.status != "pending" },
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Limpar conversa")
                    }
                    Spacer(Modifier.width(4.dp))
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .imePadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    AnimatedVisibility(
                        visible = pendingQuestion != null,
                        enter = fadeIn(tween(160)),
                        exit = fadeOut(tween(120)),
                    ) {
                        pendingQuestion?.let { question ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Rounded.Reply,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Respondendo à pergunta do agente",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                        Text(
                                            question.text,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    AnimatedVisibility(
                        visible = quote != null && pendingQuestion == null,
                        enter = fadeIn(tween(160)),
                        exit = fadeOut(tween(120)),
                    ) {
                        quote?.let { currentQuote ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Rounded.Reply,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Respondendo ao agente",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        Text(
                                            currentQuote.text,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(onClick = { quote = null }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Cancelar resposta")
                                    }
                                }
                            }
                        }
                    }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.take(2000) },
                        placeholder = {
                            Text(
                                when {
                                    !supported -> "Atualize o hub para conversar"
                                    pendingQuestion != null -> "Responder ao agente…"
                                    else -> "Mensagem para o agente…"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        enabled = supported,
                        maxLines = 4,
                        shape = RoundedCornerShape(24.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { send() }),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester),
                    )
                    Surface(
                        shape = CircleShape,
                        color = if (text.isNotBlank() && supported) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    ) {
                        IconButton(
                            onClick = { send() },
                            enabled = text.isNotBlank() && supported,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Send,
                                contentDescription = "Enviar",
                                tint = if (text.isNotBlank() && supported) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
                }
            }
        },
    ) { padding ->
        if (!supported) {
            Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Rounded.ChatBubbleOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(46.dp),
                )
                Text(
                    "Atualize o hub",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 14.dp),
                )
                Text(
                    "A conversa com o agente chegou na versão 1.1. Atualize o hub no Linux para liberar.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            return@Scaffold
        }

        if (messages.isEmpty() && questions.isEmpty()) {
            Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Reveal {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        ) {
                            Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.ChatBubbleOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp),
                                )
                            }
                        }
                        Text(
                            "Converse enquanto ele trabalha",
                            style = MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 16.dp),
                        )
                        Text(
                            "Peça um ajuste, tire uma dúvida ou diga o que priorizar. " +
                                "O agente recebe no próximo passo e responde aqui.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
            return@Scaffold
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(
                items = thread,
                key = { _, item -> item.key },
            ) { index, item ->
                val previousDay = thread.getOrNull(index - 1)?.let { dayLabel(it.createdAt) }
                val day = dayLabel(item.createdAt)
                if (day != previousDay) {
                    Text(
                        text = day.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = if (index == 0) 0.dp else 8.dp, bottom = 2.dp),
                        textAlign = TextAlign.Center,
                    )
                }
                val message = item.message
                val question = item.question
                val answer = item.answer
                when {
                    message != null -> Column(Modifier.animateContentSize()) {
                        MessageBubble(
                            message = message,
                            onRetry = {
                                scope.launch {
                                    runCatching { repository.retryMessage(message) }
                                        .onFailure { snackbar.showSnackbar("Ainda não consegui enviar.") }
                                }
                            },
                        )
                        message.reply?.let { reply ->
                            SwipeToReply(
                                onReply = {
                                    quote = ChatQuote(id = message.id, text = reply.text.take(300))
                                    focusRequester.requestFocus()
                                },
                            ) {
                                AgentBubble(text = reply.text, time = reply.createdAt)
                            }
                        }
                    }
                    question != null && answer == null -> Column(Modifier.animateContentSize()) {
                        QuestionBubble(
                            question = question,
                            onOption = { optionIndex -> answerOption(question, optionIndex) },
                        )
                    }
                    question != null && answer != null -> Column(Modifier.animateContentSize()) {
                        QuestionAnswerBubble(question = question, answer = answer)
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }

        if (showClearDialog) {
            AlertDialog(
                onDismissRequest = { showClearDialog = false },
                title = { Text("Limpar conversa?") },
                text = { Text("Apaga o histórico da conversa e as perguntas já respondidas no app e no hub. Perguntas pendentes e avisos do mural não são afetados.") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showClearDialog = false
                            val toCancel = messages
                            scope.launch {
                                runCatching { repository.clearConversation() }
                                    .onSuccess {
                                        NotificationHelper.cancelReplies(context, toCancel)
                                        quote = null
                                        snackbar.showSnackbar("Conversa limpa.")
                                    }
                                    .onFailure { snackbar.showSnackbar("O hub não respondeu; nada foi apagado.") }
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
private fun AgentPill(agent: AgentPresence?) {
    val working = agent?.online == true && agent?.active == true
    val online = agent?.online == true
    val color = when {
        working -> MaterialTheme.colorScheme.secondary
        !online -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.primary
    }
    val label = when {
        working -> "trabalhando"
        !online -> "sem sinal"
        else -> "parado"
    }
    val pulse by rememberInfiniteTransition(label = "agent-pulse").animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "agent-alpha",
    )
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .background(
                        if (working) color.copy(alpha = pulse) else color,
                        CircleShape,
                    ),
            )
            Spacer(Modifier.width(6.dp))
            AnimatedContent(
                targetState = label,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                label = "agent-label",
            ) { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MessageBubble(message: ChatMessage, onRetry: () -> Unit) {
    val failed = message.status == MessageStatus.Failed
    val sending = message.status == MessageStatus.Sending
    val bubbleColor = if (failed) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primary
    }
    val textColor = if (failed) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onPrimary
    }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(horizontalAlignment = Alignment.End) {
            Surface(
                shape = RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp),
                color = bubbleColor,
                modifier = Modifier.widthIn(max = 320.dp),
            ) {
                Column(Modifier.padding(horizontal = 15.dp, vertical = 10.dp)) {
                    message.quote?.text?.let { quoted ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = textColor.copy(alpha = 0.14f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(horizontal = 9.dp, vertical = 6.dp)) {
                                Text(
                                    "em resposta ao agente",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = textColor.copy(alpha = 0.7f),
                                )
                                Text(
                                    quoted,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = textColor.copy(alpha = 0.9f),
                                    maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = textColor,
                    )
                }
            }
            Row(
                modifier = Modifier.padding(top = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (failed) {
                    Icon(
                        Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp),
                    )
                    TextButton(onClick = onRetry) {
                        Text("reenviar", style = MaterialTheme.typography.labelSmall)
                    }
                } else {
                    Text(
                        text = statusLabel(message.status),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (sending) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = clockTime(message.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SwipeToReply(
    onReply: () -> Unit,
    content: @Composable () -> Unit,
) {
    var drag by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val settle = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val threshold = 52.dp
    val maxDistance = 90.dp
    val thresholdPx = with(androidx.compose.ui.platform.LocalDensity.current) { threshold.toPx() }
    val maxPx = with(androidx.compose.ui.platform.LocalDensity.current) { maxDistance.toPx() }
    val offset = if (dragging) drag else settle.value
    val reveal = (offset / thresholdPx).coerceIn(0f, 1f)

    Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .matchParentSize()
                .padding(start = 10.dp)
                .graphicsLayer { alpha = reveal },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.Reply,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = offset }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            dragging = true
                            drag = 0f
                        },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            drag = (drag + amount).coerceIn(0f, maxPx)
                        },
                        onDragEnd = {
                            val shouldReply = drag >= thresholdPx
                            dragging = false
                            val start = drag
                            drag = 0f
                            scope.launch {
                                settle.snapTo(start)
                                settle.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 500f))
                            }
                            if (shouldReply) onReply()
                        },
                        onDragCancel = {
                            dragging = false
                            drag = 0f
                            scope.launch { settle.snapTo(0f) }
                        },
                    )
                },
        ) {
            content()
        }
    }
}

@Composable
private fun AgentBubble(text: String, time: String) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterStart,
    ) {
        Column(horizontalAlignment = Alignment.Start) {
            Surface(
                shape = RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.widthIn(max = 320.dp),
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                )
            }
            Text(
                text = "agente · ${clockTime(time)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, start = 4.dp),
            )
        }
    }
}

private data class ThreadItem(
    val key: String,
    val createdAt: String,
    val message: ChatMessage? = null,
    val question: Question? = null,
    val answer: QuestionAnswer? = null,
)

private fun buildThread(messages: List<ChatMessage>, questions: List<Question>): List<ThreadItem> {
    val items = mutableListOf<ThreadItem>()
    for (message in messages) {
        items.add(
            ThreadItem(
                key = "m:${message.clientId ?: message.id}",
                createdAt = message.createdAt,
                message = message,
            ),
        )
    }
    for (question in questions) {
        items.add(
            ThreadItem(
                key = "q:${question.id}",
                createdAt = question.createdAt,
                question = question,
            ),
        )
        val answer = question.answer
        if (answer != null) {
            items.add(
                ThreadItem(
                    key = "qa:${question.id}",
                    createdAt = answer.createdAt.ifBlank { question.createdAt },
                    question = question,
                    answer = answer,
                ),
            )
        }
    }
    return items.sortedBy { it.createdAt }
}

@Composable
private fun QuestionBubble(question: Question, onOption: (Int) -> Unit) {
    val pending = question.status == "pending"
    val expired = question.status == "expired"
    val label = when {
        pending -> "pergunta do agente · aguardando"
        expired -> "pergunta do agente · sem resposta"
        else -> "pergunta do agente"
    }
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterStart,
    ) {
        Column(horizontalAlignment = Alignment.Start) {
            Surface(
                shape = RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (pending) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier.widthIn(max = 320.dp),
            ) {
                Column(Modifier.padding(horizontal = 15.dp, vertical = 10.dp)) {
                    Text(
                        text = question.text,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    if (pending && question.options.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            question.options.take(2).forEachIndexed { optionIndex, option ->
                                OutlinedButton(
                                    onClick = { onOption(optionIndex) },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = option,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 2,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Text(
                text = "$label · ${clockTime(question.createdAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, start = 4.dp),
            )
        }
    }
}

@Composable
private fun QuestionAnswerBubble(question: Question, answer: QuestionAnswer) {
    val time = answer.createdAt.ifBlank { question.createdAt }
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(horizontalAlignment = Alignment.End) {
            Surface(
                shape = RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.widthIn(max = 320.dp),
            ) {
                Text(
                    text = answer.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                )
            }
            Text(
                text = "você · resposta à pergunta · ${clockTime(time)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, end = 4.dp),
            )
        }
    }
}

private fun statusLabel(status: MessageStatus): String = when (status) {
    MessageStatus.Sending -> "enviando…"
    MessageStatus.Failed -> "não enviou"
    MessageStatus.Queued -> "na fila"
    MessageStatus.Claimed -> "entregando"
    MessageStatus.Delivered -> "entregue"
    MessageStatus.Replied -> "respondida"
}
