package com.example.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.ShortText
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.SocialUploadState
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo

private val POST_TYPES = listOf(
    "TEXT" to "Text",
    "PHOTO" to "Photo",
    "MULTI_IMAGE" to "Carousel",
    "VIDEO" to "Video",
    "SHORT" to "Short"
)

private val AUDIENCE_OPTIONS = listOf(
    "PUBLIC" to "Public",
    "FRIENDS" to "Friends",
    "PRIVATE" to "Only Me"
)

@Composable
fun CreateSocialPostDialog(
    uploadState: SocialUploadState,
    onCreate: (
        postType: String,
        caption: String,
        mediaUris: List<Uri>,
        externalVideoUrl: String,
        audience: String
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var postType by remember { mutableStateOf("TEXT") }
    var caption by remember { mutableStateOf("") }
    var externalVideoUrl by remember { mutableStateOf("") }
    var audience by remember { mutableStateOf("PUBLIC") }
    val pickedUris = remember { mutableStateListOf<Uri>() }

    val singlePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pickedUris.clear()
            pickedUris.add(uri)
        }
    }

    val multiPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 6)
    ) { uris ->
        if (uris.isNotEmpty()) {
            pickedUris.clear()
            pickedUris.addAll(uris.take(6))
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pickedUris.clear()
            pickedUris.add(uri)
        }
    }

    val isUploading = uploadState is SocialUploadState.Uploading

    AlertDialog(
        onDismissRequest = { if (!isUploading) onDismiss() },
        title = { Text("Create Social Post") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Post Format", style = MaterialTheme.typography.labelLarge, color = AquaTeal)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(POST_TYPES) { (key, label) ->
                        FilterChip(
                            selected = postType == key,
                            onClick = {
                                if (!isUploading) {
                                    postType = key
                                    pickedUris.clear()
                                }
                            },
                            enabled = !isUploading,
                            label = { Text(label) },
                            leadingIcon = {
                                val icon = when (key) {
                                    "PHOTO" -> Icons.Default.AddPhotoAlternate
                                    "MULTI_IMAGE" -> Icons.Default.Collections
                                    "VIDEO" -> Icons.Default.Videocam
                                    "SHORT" -> Icons.Default.VideoLibrary
                                    else -> Icons.Default.ShortText
                                }
                                Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier.testTag("social_type_$key")
                        )
                    }
                }

                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it.take(1500) },
                    label = { Text(if (postType == "TEXT") "What's on your mind?" else "Caption & hashtags") },
                    minLines = 3,
                    maxLines = 6,
                    enabled = !isUploading,
                    supportingText = { Text("${caption.length}/1500") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("social_caption_input")
                )

                if (postType != "TEXT") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                when (postType) {
                                    "PHOTO" -> singlePhotoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                    "MULTI_IMAGE" -> multiPhotoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                    "VIDEO", "SHORT" -> videoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                }
                            },
                            enabled = !isUploading,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("social_pick_media_button")
                        ) {
                            Icon(
                                if (postType == "VIDEO" || postType == "SHORT") Icons.Default.Videocam else Icons.Default.AddPhotoAlternate,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                when {
                                    pickedUris.isNotEmpty() -> "Picked (${pickedUris.size})"
                                    postType == "MULTI_IMAGE" -> "Pick Photos (max 6)"
                                    postType == "PHOTO" -> "Pick Photo"
                                    else -> "Pick Video"
                                }
                            )
                        }
                    }

                    if (postType == "VIDEO" || postType == "SHORT") {
                        OutlinedTextField(
                            value = externalVideoUrl,
                            onValueChange = { externalVideoUrl = it.take(500) },
                            label = { Text("Or HTTPS video link (optional)") },
                            singleLine = true,
                            enabled = !isUploading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("social_video_url_input")
                        )
                    }

                    if (pickedUris.isNotEmpty() && (postType == "PHOTO" || postType == "MULTI_IMAGE")) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(pickedUris) { uri ->
                                val previewBitmap = remember(uri) {
                                    runCatching {
                                        context.contentResolver.openInputStream(uri)?.use {
                                            BitmapFactory.decodeStream(it)
                                        }
                                    }.getOrNull()
                                }
                                if (previewBitmap != null) {
                                    Image(
                                        bitmap = previewBitmap.asImageBitmap(),
                                        contentDescription = "Selected post image",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(84.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                    )
                                } else {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.size(84.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text("Img", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Text("Audience", style = MaterialTheme.typography.labelLarge, color = ElectricIndigo)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AUDIENCE_OPTIONS.forEach { (key, label) ->
                        FilterChip(
                            selected = audience == key,
                            onClick = { if (!isUploading) audience = key },
                            enabled = !isUploading,
                            label = { Text(label) },
                            leadingIcon = {
                                if (key == "PUBLIC") {
                                    Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(14.dp))
                                }
                            },
                            modifier = Modifier.testTag("social_audience_$key")
                        )
                    }
                }

                if (uploadState is SocialUploadState.Uploading) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(uploadState.statusText, style = MaterialTheme.typography.labelSmall, color = AquaTeal)
                        LinearProgressIndicator(
                            progress = { uploadState.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else if (uploadState is SocialUploadState.Error) {
                    Surface(
                        color = CoralRose.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = uploadState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = CoralRose,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onCreate(postType, caption, pickedUris.toList(), externalVideoUrl, audience)
                },
                enabled = !isUploading,
                modifier = Modifier.testTag("social_publish_button")
            ) {
                Text(if (isUploading) "Publishing..." else "Publish")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isUploading) {
                Text("Cancel")
            }
        }
    )
}

internal fun decodeBase64Bitmap(base64: String): android.graphics.Bitmap? {
    if (base64.isBlank()) return null
    return runCatching {
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()
}
