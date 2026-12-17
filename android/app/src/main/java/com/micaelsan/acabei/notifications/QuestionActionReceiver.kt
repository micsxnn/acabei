package com.micaelsan.acabei.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.micaelsan.acabei.AcabeiApp
import com.micaelsan.acabei.data.AcabeiSettings
import com.micaelsan.acabei.data.QuestionFailure
import com.micaelsan.acabei.util.AcabeiIntents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

// Responde uma pergunta direto da notificação, sem abrir o app.
class QuestionActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val questionId = intent.getStringExtra(AcabeiIntents.EXTRA_QUESTION_ID) ?: return
        var optionIndex: Int? = null
        var text: String? = null
        when (intent.action) {
            AcabeiIntents.ACTION_QUESTION_OPTION -> {
                val index = intent.getIntExtra(AcabeiIntents.EXTRA_OPTION_INDEX, -1)
                if (index < 0) return
                optionIndex = index
            }
            AcabeiIntents.ACTION_QUESTION_REPLY -> {
                val reply = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(AcabeiIntents.KEY_QUESTION_REPLY)
                    ?.toString()
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: return
                text = reply
            }
            else -> return
        }
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val selectedIndex = optionIndex
        val selectedText = text
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repository = (appContext as AcabeiApp).repository
                try {
                    repository.answerQuestion(
                        questionId = questionId,
                        text = selectedText,
                        optionIndex = selectedIndex,
                        via = "notification",
                    )
                    NotificationHelper.cancelQuestion(appContext, questionId)
                } catch (error: Exception) {
                    val terminal = QuestionFailure.terminalStatus(error)
                    if (terminal != null) {
                        repository.markQuestionTerminal(questionId, terminal)
                        NotificationHelper.cancelQuestion(appContext, questionId)
                    } else {
                        val question = repository.questions.value.firstOrNull { it.id == questionId }
                        if (question != null) {
                            val settings = repository.settings.value ?: AcabeiSettings()
                            NotificationHelper(appContext).notifyQuestion(
                                question = question,
                                settings = settings,
                                errorMessage = "Não consegui enviar. Verifique a conexão e tente de novo.",
                            )
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
