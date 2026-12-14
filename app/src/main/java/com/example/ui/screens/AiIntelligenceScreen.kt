package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.os.Bundle
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.ai.ChatMessage
import com.example.ai.ChatSessionSummary
import com.example.ai.MessageSender
import com.example.ui.HealthMindViewModel
import com.example.ui.theme.*
import kotlinx.coroutines.launch
import java.util.*

@Composable
fun AiIntelligenceScreen(
    viewModel: HealthMindViewModel,
    initialPrompt: String? = null,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    var inputQuery by remember { mutableStateOf(initialPrompt ?: "") }
    var isHistoryMenuExpanded by remember { mutableStateOf(false) }
    var chatToDelete by remember { mutableStateOf<ChatSessionSummary?>(null) }
    var isListening by remember { mutableStateOf(false) }
    var voiceStatus by remember { mutableStateOf<String?>(null) }
    var textBeforeVoice by remember { mutableStateOf("") }
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val latestInputQuery = rememberUpdatedState(inputQuery)
    val latestVoiceBase = rememberUpdatedState(textBeforeVoice)
    val latestInputSetter = rememberUpdatedState<(String) -> Unit> { inputQuery = it }
    val speechRecognizer = remember(context) {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        } else null
    }

    DisposableEffect(speechRecognizer) {
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            private fun applyTranscript(bundle: android.os.Bundle?) {
                val phrase = bundle
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (phrase.isNotBlank()) {
                    val base = latestVoiceBase.value.trim()
                    latestInputSetter.value(listOf(base, phrase).filter { it.isNotBlank() }.joinToString(" "))
                }
            }

            override fun onReadyForSpeech(params: Bundle?) {
                isListening = true
                voiceStatus = "Listening… speak now"
            }

            override fun onBeginningOfSpeech() {
                voiceStatus = "Listening…"
            }

            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                voiceStatus = "Finishing transcription…"
            }

            override fun onError(error: Int) {
                isListening = false
                voiceStatus = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        "I didn’t catch that. Tap the mic and try again."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        "Allow microphone access to use voice input."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "Voice recognition needs an internet connection."
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                        "Voice recognition is busy. Try again in a moment."
                    else -> "Voice input stopped. Tap the mic to try again."
                }
            }

            override fun onResults(results: Bundle?) {
                applyTranscript(results)
                isListening = false
                voiceStatus = if (results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).isNullOrEmpty()) {
                    "No speech was recognized. Tap the mic to try again."
                } else {
                    "Voice input added. Review it, then tap send."
                }
            }

            override fun onPartialResults(partialResults: Bundle?) = applyTranscript(partialResults)
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        onDispose {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
    }

    val startVoiceRecognition: () -> Unit = {
        val recognizer = speechRecognizer
        if (recognizer == null) {
            voiceStatus = "Voice recognition isn’t available on this device."
        } else {
            textBeforeVoice = latestInputQuery.value
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            runCatching { recognizer.startListening(request) }
                .onSuccess {
                    isListening = true
                    voiceStatus = "Listening… speak now"
                }
                .onFailure {
                    isListening = false
                    voiceStatus = "Couldn’t start voice input. Check microphone access and try again."
                }
        }
    }
    val microphonePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoiceRecognition()
        else voiceStatus = "Allow microphone access in Android settings to use voice input."
    }

    LaunchedEffect(uiState.chatMessages.size, uiState.chatMessages.lastOrNull()?.text?.length) {
        if (uiState.chatMessages.isNotEmpty()) {
            listState.scrollToItem(uiState.chatMessages.size - 1)
        }
    }

    LaunchedEffect(chatToDelete?.id, uiState.chatSessions, uiState.deletingChatSessionId) {
        val selectedSession = chatToDelete ?: return@LaunchedEffect
        if (uiState.deletingChatSessionId != selectedSession.id &&
            uiState.chatSessions.none { it.id == selectedSession.id }
        ) {
            chatToDelete = null
        }
    }

    val suggestionQuestions = listOf(
        "I've been feeling anxious lately, any tips?",
        "How is my activity trending this week?",
        "Can you help me improve my sleep routine?",
        "Explain what my resting heart rate means"
    )
    val hasChatSyncFailure = uiState.chatMessages.any { it.syncStatus == com.example.ai.ChatSyncStatus.FAILED }
    val isChatHistorySyncing = uiState.chatMessages.any { it.syncStatus == com.example.ai.ChatSyncStatus.PENDING }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(WarmBackground)
            .imePadding()
    ) {
        // Top Header matching Screen 8
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(PrimaryLight.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = PrimaryTerracotta,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = "AI Health Assistant",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    ),
                    color = TextPrimary
                )
                Text(
                    text = "Here to support you 24/7",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = TextSecondary
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            IconButton(onClick = { viewModel.startNewChat() }, enabled = !uiState.isChatLoading) {
                Icon(Icons.Default.Add, contentDescription = "New chat", tint = PrimaryTerracotta)
            }
            Box {
                IconButton(onClick = { isHistoryMenuExpanded = true }, enabled = !uiState.isChatLoading) {
                    Icon(Icons.Default.History, contentDescription = "Chat history", tint = PrimaryTerracotta)
                }
                DropdownMenu(
                    expanded = isHistoryMenuExpanded,
                    onDismissRequest = { isHistoryMenuExpanded = false }
                ) {
                    if (uiState.chatSessions.isEmpty()) {
                        DropdownMenuItem(
                            text = { Text("No saved conversations") },
                            onClick = { isHistoryMenuExpanded = false },
                            enabled = false
                        )
                    } else {
                        uiState.chatSessions.forEach { session ->
                            DropdownMenuItem(
                                text = { Text(session.title, maxLines = 1) },
                                onClick = {
                                    isHistoryMenuExpanded = false
                                    viewModel.loadChatSession(session.id)
                                },
                                trailingIcon = {
                                    IconButton(
                                        onClick = {
                                            isHistoryMenuExpanded = false
                                            chatToDelete = session
                                        },
                                        enabled = uiState.deletingChatSessionId == null
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Delete,
                                            contentDescription = "Delete ${session.title}",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = WarmBorder)

        // Suggestion Chips
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(suggestionQuestions) { prompt ->
                AssistChip(
                    onClick = { viewModel.sendChatMessage(prompt) },
                    label = { Text(prompt, maxLines = 1, fontSize = 11.sp) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Lightbulb,
                            contentDescription = null,
                            tint = PrimaryTerracotta,
                            modifier = Modifier.size(14.dp)
                        )
                    },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = WarmSurface,
                        labelColor = TextPrimary
                    ),
                    border = BorderStroke(1.dp, WarmBorder)
                )
            }
        }

        if (hasChatSyncFailure || isChatHistorySyncing) {
            val failureMessage = uiState.chatSyncError
                ?: "Some messages are saved on this phone but haven’t reached cloud history."
            Surface(
                color = if (hasChatSyncFailure) HealthWarning.copy(alpha = 0.12f) else WarmSurfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (hasChatSyncFailure) Icons.Default.CloudOff else Icons.Default.Sync,
                        contentDescription = null,
                        tint = if (hasChatSyncFailure) HealthWarning else TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (hasChatSyncFailure) failureMessage else "Saved on this phone · cloud backup is queued and will retry automatically.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (hasChatSyncFailure || isChatHistorySyncing) {
                        TextButton(
                            onClick = { viewModel.retryCurrentChatHistorySync() },
                            enabled = !uiState.isChatLoading,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Retry", color = PrimaryTerracotta, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Chat Message List
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            items(uiState.chatMessages) { msg ->
                AiMessageBubble(
                    message = msg,
                    onQuickAction = { action -> viewModel.sendChatMessage(action) },
                    onRetry = { viewModel.retryLastChatMessage() }
                )
            }

            if (uiState.isChatLoading) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = PrimaryTerracotta,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Generating response…",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { viewModel.cancelAiResponse() }) {
                            Text("Stop", color = TextSecondary)
                        }
                    }
                }
            }
        }

        // Bottom Bar: "Ask anything...", Mic, Send
        Surface(
            color = WarmSurface,
            border = BorderStroke(1.dp, WarmBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (voiceStatus != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Default.Mic else Icons.Default.Info,
                            contentDescription = null,
                            tint = if (isListening) PrimaryTerracotta else TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = voiceStatus.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { voiceStatus = null }, contentPadding = PaddingValues(0.dp)) {
                            Text("Dismiss", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = inputQuery,
                        onValueChange = { inputQuery = it },
                        placeholder = { Text("Ask anything...", color = TextTertiary) },
                        maxLines = 3,
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PrimaryTerracotta,
                            unfocusedBorderColor = WarmBorder,
                            focusedContainerColor = WarmBackground,
                            unfocusedContainerColor = WarmBackground
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ai_chat_input_field")
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    IconButton(
                        onClick = {
                            if (isListening) {
                                speechRecognizer?.stopListening()
                                voiceStatus = "Finishing transcription…"
                            } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                startVoiceRecognition()
                            } else {
                                microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        enabled = !uiState.isChatLoading,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (isListening) PrimaryTerracotta.copy(alpha = 0.15f) else WarmSurfaceVariant)
                            .testTag("ai_chat_mic_button")
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = if (isListening) "Stop voice input" else "Start voice input",
                            tint = if (isListening) PrimaryTerracotta else TextSecondary,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    IconButton(
                        onClick = {
                            val q = inputQuery.trim()
                            if (q.isNotEmpty()) {
                                viewModel.sendChatMessage(q)
                                inputQuery = ""
                                voiceStatus = null
                            }
                        },
                        enabled = !uiState.isChatLoading,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(PrimaryTerracotta)
                            .testTag("ai_chat_send_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send",
                            tint = WarmSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    chatToDelete?.let { session ->
        val deleting = uiState.deletingChatSessionId == session.id
        AlertDialog(
            onDismissRequest = { chatToDelete = null },
            title = { Text("Delete this chat?") },
            text = { Text("\"${session.title}\" will be removed from this phone now. Cloud deletion will run in the background and retry if the connection is unavailable.") },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.deleteChatSession(session.id) },
                    enabled = !deleting
                ) {
                    if (deleting) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { chatToDelete = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = WarmSurface
        )
    }
}

@Composable
private fun AiMessageBubble(
    message: ChatMessage,
    onQuickAction: (String) -> Unit,
    onRetry: () -> Unit
) {
    val isUser = message.sender == MessageSender.USER

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth(0.92f),
            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
        ) {
            if (!isUser) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(PrimaryLight.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = PrimaryTerracotta, modifier = Modifier.size(16.dp))
                }
                Spacer(modifier = Modifier.width(8.dp))
            }

            Surface(
                color = if (isUser) PrimaryLight.copy(alpha = 0.3f) else WarmSurface,
                shape = RoundedCornerShape(
                    topStart = 18.dp,
                    topEnd = 18.dp,
                    bottomStart = if (isUser) 18.dp else 4.dp,
                    bottomEnd = if (isUser) 4.dp else 18.dp
                ),
                border = if (!isUser) BorderStroke(1.dp, WarmBorder) else null,
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                        color = TextPrimary
                    )

                    if (message.isError) {
                        TextButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 0.dp)) {
                            Text("Retry", color = PrimaryTerracotta, fontWeight = FontWeight.Bold)
                        }
                    }

                    // If anxious or breathing suggestions are made, offer action pills matching Screen 8
                    if (!isUser && message.text.contains("breathing", ignoreCase = true)) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onQuickAction("Guide me through a 5-minute breathing session") },
                                colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text("Yes, start now", fontSize = 12.sp, color = WarmSurface)
                            }
                            OutlinedButton(
                                onClick = { onQuickAction("Maybe later, thank you") },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text("Maybe later", fontSize = 12.sp, color = TextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}
