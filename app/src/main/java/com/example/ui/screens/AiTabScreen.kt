package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.UiState
import com.example.model.ContactEntry
import com.example.model.EntertainmentSuggestion
import com.example.model.SharedAiSession
import com.example.model.SharedAiTurn
import com.example.ui.components.GlassCard
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.VioletPulse
import com.example.viewmodel.AiStreamState
import java.util.Locale

private val AI_MODES = listOf(
    "ASSISTANT" to "Assistant",
    "ENTERTAINMENT" to "Watch Finder",
    "TRANSLATE" to "Translate",
    "BRAINSTORM" to "Brainstorm"
)

@Composable
fun AiTabScreen(
    sessionsState: UiState<List<SharedAiSession>>,
    selectedSessionId: String?,
    turns: List<SharedAiTurn>,
    streamState: AiStreamState,
    entertainmentSuggestions: List<EntertainmentSuggestion>,
    attachedImage: Bitmap?,
    ttsEnabled: Boolean,
    contacts: List<ContactEntry>,
    currentUserName: String,
    sharedChatContextExcerpt: String?,
    isOverlay: Boolean,
    onBack: () -> Unit,
    onSelectSession: (String) -> Unit,
    onCreateSession: (title: String, mode: String, memberUids: List<String>, consentGranted: Boolean) -> Unit,
    onUpdateSessionSettings: (SharedAiSession, String, Boolean) -> Unit,
    onAttachImage: (Bitmap?) -> Unit,
    onToggleTts: () -> Unit,
    onSendPrompt: (SharedAiSession, String, String?, (String) -> Unit) -> Unit,
    onClearError: () -> Unit,
    onLaunchWatchFromSuggestion: (EntertainmentSuggestion, List<String>) -> Unit
) {
    if (isOverlay) {
        BackHandler(onBack = onBack)
    }

    val context = LocalContext.current
    var promptDraft by remember { mutableStateOf("") }
    var showCreateDialog by remember { mutableStateOf(false) }
    var voiceStatusError by remember { mutableStateOf<String?>(null) }

    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember(context) {
        lateinit var engine: TextToSpeech
        engine = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                engine.language = Locale.getDefault()
                ttsReady = true
            }
        }
        engine
    }

    DisposableEffect(Unit) {
        onDispose {
            tts.stop()
            tts.shutdown()
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onAttachImage(decodeScaledBitmap(context, uri))
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                promptDraft = if (promptDraft.isBlank()) spoken else "$promptDraft $spoken"
            }
        }
    }

    val sessionList = (sessionsState as? UiState.Success)?.data.orEmpty()
    val activeSession = sessionList.firstOrNull { it.id == selectedSessionId } ?: sessionList.firstOrNull()

    if (showCreateDialog) {
        CreateAiSessionDialog(
            contacts = contacts,
            hasChatContext = !sharedChatContextExcerpt.isNullOrBlank(),
            onCreate = { title, mode, members, consent ->
                showCreateDialog = false
                onCreateSession(title, mode, members, consent)
            },
            onDismiss = { showCreateDialog = false }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .then(
                if (isOverlay) Modifier.statusBarsPadding().navigationBarsPadding().imePadding()
                else Modifier
            )
    ) {
        // Header
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isOverlay) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("ai_back_button")) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = VioletPulse,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (activeSession != null && activeSession.memberUids.size > 1) {
                                "Shared AI Room"
                            } else {
                                "TOGETHER AI"
                            },
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Real-time Gemini co-pilot, translator & watch finder",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            if (ttsEnabled) tts.stop()
                            onToggleTts()
                        },
                        modifier = Modifier.testTag("ai_tts_toggle_button")
                    ) {
                        Icon(
                            imageVector = if (ttsEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = if (ttsEnabled) "Disable voice read-aloud" else "Enable voice read-aloud",
                            tint = if (ttsEnabled) AquaTeal else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { showCreateDialog = true },
                        modifier = Modifier.testTag("ai_new_session_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "New AI session", tint = VioletPulse)
                    }
                }

                if (sessionList.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(sessionList, key = { it.id }) { session ->
                            FilterChip(
                                selected = activeSession?.id == session.id,
                                onClick = { onSelectSession(session.id) },
                                label = {
                                    val count = session.memberUids.size
                                    Text(if (count > 1) "${session.title} ($count)" else session.title)
                                }
                            )
                        }
                    }
                }

                if (activeSession != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AI_MODES) { (key, label) ->
                            FilterChip(
                                selected = activeSession.mode == key,
                                onClick = {
                                    onUpdateSessionSettings(activeSession, key, activeSession.contextConsentGranted)
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = when (key) {
                                            "ENTERTAINMENT" -> Icons.Default.Movie
                                            "TRANSLATE" -> Icons.Default.Translate
                                            "BRAINSTORM" -> Icons.Default.Lightbulb
                                            else -> Icons.Default.AutoAwesome
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(label) }
                            )
                        }
                    }

                    if (!sharedChatContextExcerpt.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Include Recent Chat Context", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    text = "Opt-in only: private chats remain hidden unless enabled.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = activeSession.contextConsentGranted,
                                onCheckedChange = { checked ->
                                    onUpdateSessionSettings(activeSession, activeSession.mode, checked)
                                },
                                modifier = Modifier.testTag("ai_context_consent_switch")
                            )
                        }
                    }
                }
            }
        }

        // Main Content Area
        Box(modifier = Modifier.weight(1f)) {
            when (sessionsState) {
                UiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                is UiState.Error -> {
                    GlassCard(
                        accentBorder = CoralRose,
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text(sessionsState.message, color = CoralRose)
                    }
                }
                is UiState.Success -> {
                    if (activeSession == null) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = VioletPulse,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("Start a Shared or Personal AI Room", style = MaterialTheme.typography.titleLarge)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Brainstorm projects together, translate messages live, analyze photos, or ask AI to pick something to watch together.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(18.dp))
                            Button(
                                onClick = {
                                    onCreateSession("Personal AI Studio", "ASSISTANT", emptyList(), false)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ai_quick_personal_button")
                            ) {
                                Text("Start Personal Assistant")
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = {
                                    onCreateSession("Movie & Watch Finder", "ENTERTAINMENT", emptyList(), false)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ai_quick_entertainment_button")
                            ) {
                                Icon(Icons.Default.Movie, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Open Entertainment Finder")
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(onClick = { showCreateDialog = true }) {
                                Text("Create Shared Group AI Session")
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (turns.isEmpty() && streamState is AiStreamState.Idle) {
                                item {
                                    GlassCard(accentBorder = VioletPulse.copy(alpha = 0.45f)) {
                                        Text(
                                            text = when (activeSession.mode) {
                                                "ENTERTAINMENT" -> "Ask for a mood, genre, or open-source short film to watch together (e.g., \"funny short sci-fi\" or \"relaxing nature docs\")."
                                                "TRANSLATE" -> "Paste text or speak a phrase to translate naturally for global conversations."
                                                "BRAINSTORM" -> "Describe your idea, trip, or project to co-create action plans in real time."
                                                else -> "Ask anything, attach a photo with the image button, or tap the mic to speak."
                                            },
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                }
                            }

                            items(turns, key = { it.id }) { turn ->
                                val isUser = turn.role == "user"
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(18.dp),
                                        color = if (isUser) ElectricIndigo else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.widthIn(max = 330.dp)
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text(
                                                text = if (isUser) turn.authorName else "TOGETHER AI",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isUser) Color.White.copy(alpha = 0.8f) else VioletPulse,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = turn.text,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = if (isUser) Color.White else MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }

                            if (streamState is AiStreamState.Streaming) {
                                item {
                                    Surface(
                                        shape = RoundedCornerShape(18.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.widthIn(max = 330.dp)
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text("TOGETHER AI • streaming", style = MaterialTheme.typography.labelSmall, color = AquaTeal)
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(streamState.text, style = MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                }
                            }

                            if (streamState is AiStreamState.Loading) {
                                item {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.padding(8.dp)
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                        Text("Thinking together...", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }

                            if (streamState is AiStreamState.Error) {
                                item {
                                    GlassCard(accentBorder = CoralRose) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = streamState.message,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = CoralRose,
                                                modifier = Modifier.weight(1f)
                                            )
                                            TextButton(onClick = onClearError) { Text("Dismiss") }
                                        }
                                    }
                                }
                            }

                            if (entertainmentSuggestions.isNotEmpty()) {
                                item {
                                    Text("Recommended to Watch Together", style = MaterialTheme.typography.titleSmall, color = AmberGold)
                                }
                                items(entertainmentSuggestions) { suggestion ->
                                    GlassCard(accentBorder = AmberGold.copy(alpha = 0.5f)) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = suggestion.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Surface(
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = AmberGold.copy(alpha = 0.16f)
                                                ) {
                                                    Text(
                                                        text = suggestion.category,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = AmberGold,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = suggestion.whyTogether,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Button(
                                                onClick = {
                                                    onLaunchWatchFromSuggestion(suggestion, activeSession.memberUids)
                                                },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = AmberGold,
                                                    contentColor = Color.Black
                                                ),
                                                modifier = Modifier.testTag("ai_watch_suggestion_button")
                                            ) {
                                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Watch Together")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Attached Image Preview + Voice Status + Composer
        if (voiceStatusError != null) {
            Text(
                text = voiceStatusError.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = CoralRose,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )
        }

        if (attachedImage != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    bitmap = attachedImage.asImageBitmap(),
                    contentDescription = "Attached image for AI",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text("Image attached for Gemini Vision", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                IconButton(onClick = { onAttachImage(null) }) {
                    Icon(Icons.Default.Close, contentDescription = "Remove image")
                }
            }
        }

        if (activeSession != null) {
            Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 4.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.testTag("ai_attach_image_button")
                    ) {
                        Icon(Icons.Default.Image, contentDescription = "Attach photo for AI")
                    }
                    IconButton(
                        onClick = {
                            voiceStatusError = null
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to TOGETHER AI")
                            }
                            try {
                                speechLauncher.launch(intent)
                            } catch (_: Exception) {
                                voiceStatusError = "Speech recognizer unavailable on this device."
                            }
                        },
                        modifier = Modifier.testTag("ai_voice_prompt_button")
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = "Voice prompt", tint = AquaTeal)
                    }
                    OutlinedTextField(
                        value = promptDraft,
                        onValueChange = { promptDraft = it },
                        placeholder = {
                            Text(
                                if (activeSession.mode == "ENTERTAINMENT") "Describe mood or genre..."
                                else "Ask TOGETHER AI...",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        maxLines = 3,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ai_prompt_input")
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(
                        enabled = streamState !is AiStreamState.Loading,
                        onClick = {
                            val textToSend = promptDraft
                            promptDraft = ""
                            onSendPrompt(
                                activeSession,
                                textToSend.ifBlank { if (attachedImage != null) "Analyze this photo" else "" },
                                sharedChatContextExcerpt
                            ) { reply ->
                                if (ttsEnabled && ttsReady) {
                                    tts.speak(reply.take(800), TextToSpeech.QUEUE_FLUSH, null, "together_ai_reply")
                                }
                            }
                        },
                        modifier = Modifier.testTag("ai_send_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(VioletPulse),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send to AI",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateAiSessionDialog(
    contacts: List<ContactEntry>,
    hasChatContext: Boolean,
    onCreate: (String, String, List<String>, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("Team AI Co-Pilot") }
    var mode by remember { mutableStateOf("ASSISTANT") }
    var consent by remember { mutableStateOf(false) }
    val selectedMembers = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New AI Session") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text("Session Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Mode", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AI_MODES) { (key, label) ->
                        FilterChip(
                            selected = mode == key,
                            onClick = { mode = key },
                            label = { Text(label) }
                        )
                    }
                }
                if (hasChatContext) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Share chat context with AI", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(checked = consent, onCheckedChange = { consent = it })
                    }
                }
                if (contacts.isNotEmpty()) {
                    Text("Invite Friends to Shared AI", style = MaterialTheme.typography.labelLarge)
                    contacts.take(8).forEach { contact ->
                        val checked = contact.contactUid in selectedMembers
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (checked) selectedMembers.remove(contact.contactUid)
                                    else selectedMembers.add(contact.contactUid)
                                }
                            )
                            Text(contact.displayName, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onCreate(title.ifBlank { "TOGETHER AI" }, mode, selectedMembers.toList(), consent)
            }) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun decodeScaledBitmap(context: Context, uri: Uri): Bitmap? {
    return try {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        }
        val maxDim = maxOf(options.outWidth, options.outHeight).coerceAtLeast(1)
        var sampleSize = 1
        while (maxDim / sampleSize > 1024) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    } catch (_: Exception) {
        null
    }
}
