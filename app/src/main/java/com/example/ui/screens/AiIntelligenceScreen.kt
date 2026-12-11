package com.example.ui.screens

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.ChatMessage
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
    val listState = rememberLazyListState()

    LaunchedEffect(uiState.chatMessages.size) {
        if (uiState.chatMessages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.chatMessages.size - 1)
        }
    }

    val suggestionQuestions = listOf(
        "I've been feeling anxious lately, any tips?",
        "How is my activity trending this week?",
        "Can you help me improve my sleep routine?",
        "Explain what my resting heart rate means"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(WarmBackground)
    ) {
        // Top Header matching Screen 8
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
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
                IconButton(onClick = { isHistoryMenuExpanded = true }) {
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
                            text = "HealthMind AI is synthesizing your health guidance...",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        // Bottom Bar: "Ask anything...", Mic, Send
        Surface(
            color = WarmSurface,
            border = BorderStroke(1.dp, WarmBorder),
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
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

                // Mic button
                IconButton(
                    onClick = { /* Mic input */ },
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(WarmSurfaceVariant)
                ) {
                    Icon(Icons.Default.Mic, contentDescription = "Voice", tint = TextSecondary, modifier = Modifier.size(20.dp))
                }

                Spacer(modifier = Modifier.width(6.dp))

                // Send button
                IconButton(
                    onClick = {
                        val q = inputQuery.trim()
                        if (q.isNotEmpty()) {
                            viewModel.sendChatMessage(q)
                            inputQuery = ""
                        }
                    },
                    modifier = Modifier
                        .size(44.dp)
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
