package com.example.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.UiState
import com.example.model.ContactEntry
import com.example.model.WatchRoom
import com.example.ui.components.GlassCard
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.ObsidianDeep

private val STREAM_FEATURED = listOf(
    Triple("Big Buck Bunny", "aqz-KE-bpKQ", "Animation"),
    Triple("Sintel", "eRsGyueVLvQ", "Fantasy Short"),
    Triple("Tears of Steel", "R6MlUcmOul8", "Sci-Fi"),
    Triple("Cosmos Laundromat", "Y-rmzh0PI3c", "Short Film")
)

@Composable
fun TogetherStreamScreen(
    watchRoomsState: UiState<List<WatchRoom>>,
    contacts: List<ContactEntry>,
    onCreateWatchRoom: (
        title: String,
        videoTitle: String,
        youtubeVideoId: String,
        watchMode: String,
        privacy: String,
        memberUids: List<String>
    ) -> Unit,
    onOpenWatchRoom: (String) -> Unit,
    onJoinByCode: (String) -> Unit
) {
    var joinCode by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("") }
    var selectedTitle by remember { mutableStateOf(STREAM_FEATURED.first().first) }
    var selectedVideoId by remember { mutableStateOf(STREAM_FEATURED.first().second) }
    var watchMode by remember { mutableStateOf("SYNC_VIDEO") }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Column {
                Text("Together Stream", style = MaterialTheme.typography.headlineLarge)
                Text(
                    text = "Watch synchronized official YouTube embeds with live chat & voice",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Hero Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(152.dp)
                    .clip(RoundedCornerShape(22.dp))
            ) {
                AsyncImage(
                    model = R.drawable.img_watch_cinema,
                    contentDescription = "Together Stream cinema banner",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, ObsidianDeep.copy(alpha = 0.88f))))
                )
                Column(modifier = Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                    Text("Watch Parties, Perfectly Synced", style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
                    Text("Official player playback • Never rehosts or proxies copyrighted video.", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.82f))
                }
            }
        }

        // Join Room by Code
        item {
            GlassCard {
                Text("Join Existing Watch Room", style = MaterialTheme.typography.titleSmall)
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = joinCode,
                        onValueChange = { joinCode = it.filter(Char::isDigit).take(6) },
                        placeholder = { Text("6-digit room code") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("stream_join_code_input")
                    )
                    Button(
                        onClick = {
                            if (joinCode.length >= 4) {
                                onJoinByCode(joinCode)
                                joinCode = ""
                            }
                        },
                        modifier = Modifier.height(54.dp).testTag("stream_join_button")
                    ) { Text("Join") }
                }
            }
        }

        // Host New Stream Room
        item {
            GlassCard(accentBorder = AmberGold.copy(alpha = 0.45f)) {
                Text("Host a Watch Room", style = MaterialTheme.typography.titleSmall)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = watchMode == "SYNC_VIDEO",
                        onClick = { watchMode = "SYNC_VIDEO" },
                        leadingIcon = { Icon(Icons.Default.Movie, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("YouTube Sync") }
                    )
                    FilterChip(
                        selected = watchMode == "SCREEN_SHARE",
                        onClick = { watchMode = "SCREEN_SHARE" },
                        leadingIcon = { Icon(Icons.Default.ScreenShare, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Screen Share") }
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(STREAM_FEATURED) { (title, vid, _) ->
                        FilterChip(
                            selected = selectedVideoId == vid && customUrl.isBlank(),
                            onClick = {
                                selectedTitle = title
                                selectedVideoId = vid
                                customUrl = ""
                            },
                            label = { Text(title) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it.take(120) },
                    placeholder = { Text("Or paste YouTube URL / 11-char ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("stream_custom_url_input")
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        val vid = extractYouTubeVideoId(customUrl) ?: selectedVideoId
                        val vTitle = if (customUrl.isNotBlank()) "Shared Video ($vid)" else selectedTitle
                        onCreateWatchRoom(
                            "Watch: $vTitle",
                            vTitle,
                            vid,
                            watchMode,
                            "FRIENDS",
                            contacts.take(4).map { it.contactUid }
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("stream_host_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Start Watch Room")
                }
            }
        }

        // Active Rooms List
        item {
            Text("Your Watch Rooms", style = MaterialTheme.typography.titleMedium)
        }
        when (watchRoomsState) {
            UiState.Loading -> item { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            is UiState.Error -> item { Text(watchRoomsState.message, color = MaterialTheme.colorScheme.error) }
            is UiState.Success -> {
                if (watchRoomsState.data.isEmpty()) {
                    item {
                        GlassCard {
                            Text("No watch rooms yet. Start one above or enter a room code to join friends.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    items(watchRoomsState.data, key = { "str_${it.id}" }) { room ->
                        GlassCard(
                            accentBorder = if (room.playbackState == "PLAYING") AmberGold else null,
                            onClick = { onOpenWatchRoom(room.id) },
                            modifier = Modifier.testTag("stream_room_card_${room.id}")
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = AmberGold, modifier = Modifier.size(30.dp))
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(room.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${room.videoTitle} • Code ${room.inviteCode} • ${room.memberUids.size} watching",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AquaTeal
                                    )
                                }
                                Surface(shape = RoundedCornerShape(10.dp), color = AmberGold.copy(alpha = 0.16f)) {
                                    Text("Join", color = AmberGold, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}
