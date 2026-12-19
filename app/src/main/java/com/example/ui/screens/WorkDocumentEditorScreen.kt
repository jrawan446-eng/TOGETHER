package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.FormatAlignRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.core.DocBlock
import com.example.core.DocBlockType
import com.example.core.DocTextAlign
import com.example.core.DocumentCodec
import com.example.data.local.DocVersionEntity
import com.example.data.local.WorkDocumentEntity
import com.example.model.ContactEntry
import com.example.p2p.fromCsv
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.ObsidianDeep
import kotlinx.coroutines.delay

@Composable
fun WorkDocumentEditorScreen(
    document: WorkDocumentEntity,
    versions: List<DocVersionEntity>,
    contacts: List<ContactEntry>,
    activeMeetingTitle: String?,
    onBack: () -> Unit,
    onSave: (title: String, blocks: List<DocBlock>, createSnapshot: Boolean) -> Unit,
    onShareMembers: (List<String>) -> Unit,
    onReturnToMeeting: () -> Unit
) {
    BackHandler(onBack = onBack)

    var title by remember(document.id) { mutableStateOf(document.title) }
    val blocks = remember(document.id) {
        mutableStateListOf<DocBlock>().apply { addAll(DocumentCodec.decode(document.contentJson)) }
    }
    var activeBlockIndex by remember(document.id) { mutableStateOf(0) }
    var showHistory by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }

    // Auto-save debounce
    LaunchedEffect(title, blocks.toList()) {
        delay(1200L)
        onSave(title, blocks.toList(), false)
    }

    if (showHistory) {
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title = { Text("Version History (${versions.size})") },
            text = {
                if (versions.isEmpty()) {
                    Text("No snapshots saved yet. Tap Save to record a version.")
                } else {
                    LazyColumn(modifier = Modifier.height(220.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(versions) { _, ver ->
                            Surface(
                                onClick = {
                                    blocks.clear()
                                    blocks.addAll(DocumentCodec.decode(ver.snapshotJson))
                                    showHistory = false
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                    Text("v${ver.versionNumber} • ${ver.authorName}", style = MaterialTheme.typography.titleSmall)
                                    Text(ver.summary, style = MaterialTheme.typography.labelSmall, color = AquaTeal)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHistory = false }) { Text("Close") } }
        )
    }

    if (showShare) {
        val selected = remember(document.memberUidsCsv) {
            mutableStateListOf<String>().apply { addAll(document.memberUidsCsv.fromCsv()) }
        }
        AlertDialog(
            onDismissRequest = { showShare = false },
            title = { Text("Share Document") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Select contacts to collaborate via E2EE P2P sync:", style = MaterialTheme.typography.bodySmall)
                    if (contacts.isEmpty()) {
                        Text("Add contacts first to share.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        contacts.take(10).forEach { c ->
                            val checked = c.contactUid in selected
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = checked, onCheckedChange = {
                                    if (checked) selected.remove(c.contactUid) else selected.add(c.contactUid)
                                })
                                Text(c.displayName)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showShare = false
                    onShareMembers(selected.toList())
                }) { Text("Update Sharing") }
            },
            dismissButton = { TextButton(onClick = { showShare = false }) { Text("Cancel") } }
        )
    }

    val safeIndex = activeBlockIndex.coerceIn(0, (blocks.size - 1).coerceAtLeast(0))
    val activeBlock = blocks.getOrNull(safeIndex)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianDeep)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("doc_editor_back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("doc_title_input")
                )
                IconButton(onClick = { showHistory = true }, modifier = Modifier.testTag("doc_history_button")) {
                    Icon(Icons.Default.History, contentDescription = "Version history")
                }
                IconButton(onClick = { showShare = true }, modifier = Modifier.testTag("doc_share_button")) {
                    Icon(Icons.Default.Share, contentDescription = "Share document", tint = AquaTeal)
                }
                IconButton(
                    onClick = { onSave(title, blocks.toList(), true) },
                    modifier = Modifier.testTag("doc_save_button")
                ) {
                    Icon(Icons.Default.Save, contentDescription = "Save version snapshot", tint = EmeraldLive)
                }
            }
        }

        if (!activeMeetingTitle.isNullOrBlank()) {
            Surface(
                onClick = onReturnToMeeting,
                color = EmeraldLive.copy(alpha = 0.16f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.VideoCall, contentDescription = null, tint = EmeraldLive, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Live Meeting: $activeMeetingTitle", style = MaterialTheme.typography.labelMedium, color = EmeraldLive)
                    }
                    Text("Return", style = MaterialTheme.typography.labelMedium, color = EmeraldLive, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Formatting Toolbar (Req 20: headings, lists, bold, italic, underline, alignment)
        if (activeBlock != null) {
            Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DocBlockType.entries.forEach { bType ->
                        FilterChip(
                            selected = activeBlock.type == bType,
                            onClick = { blocks[safeIndex] = activeBlock.copy(type = bType, updatedAtMs = System.currentTimeMillis()) },
                            label = { Text(bType.label) },
                            modifier = Modifier.testTag("doc_type_${bType.name}")
                        )
                    }
                    IconButton(
                        onClick = { blocks[safeIndex] = activeBlock.copy(bold = !activeBlock.bold, updatedAtMs = System.currentTimeMillis()) },
                        modifier = Modifier.testTag("doc_bold_button")
                    ) {
                        Icon(Icons.Default.FormatBold, contentDescription = "Bold", tint = if (activeBlock.bold) AmberGold else MaterialTheme.colorScheme.onSurface)
                    }
                    IconButton(
                        onClick = { blocks[safeIndex] = activeBlock.copy(italic = !activeBlock.italic, updatedAtMs = System.currentTimeMillis()) },
                        modifier = Modifier.testTag("doc_italic_button")
                    ) {
                        Icon(Icons.Default.FormatItalic, contentDescription = "Italic", tint = if (activeBlock.italic) AmberGold else MaterialTheme.colorScheme.onSurface)
                    }
                    IconButton(
                        onClick = { blocks[safeIndex] = activeBlock.copy(underline = !activeBlock.underline, updatedAtMs = System.currentTimeMillis()) },
                        modifier = Modifier.testTag("doc_underline_button")
                    ) {
                        Icon(Icons.Default.FormatUnderlined, contentDescription = "Underline", tint = if (activeBlock.underline) AmberGold else MaterialTheme.colorScheme.onSurface)
                    }
                    IconButton(onClick = { blocks[safeIndex] = activeBlock.copy(align = DocTextAlign.START, updatedAtMs = System.currentTimeMillis()) }) {
                        Icon(Icons.AutoMirrored.Filled.FormatAlignLeft, contentDescription = "Align left", tint = if (activeBlock.align == DocTextAlign.START) AquaTeal else MaterialTheme.colorScheme.onSurface)
                    }
                    IconButton(onClick = { blocks[safeIndex] = activeBlock.copy(align = DocTextAlign.CENTER, updatedAtMs = System.currentTimeMillis()) }) {
                        Icon(Icons.Default.FormatAlignCenter, contentDescription = "Align center", tint = if (activeBlock.align == DocTextAlign.CENTER) AquaTeal else MaterialTheme.colorScheme.onSurface)
                    }
                    IconButton(onClick = { blocks[safeIndex] = activeBlock.copy(align = DocTextAlign.END, updatedAtMs = System.currentTimeMillis()) }) {
                        Icon(Icons.AutoMirrored.Filled.FormatAlignRight, contentDescription = "Align right", tint = if (activeBlock.align == DocTextAlign.END) AquaTeal else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }

        // Sync status bar
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "v${document.versionNumber} • ${document.syncStatus} • Auto-save ON",
                style = MaterialTheme.typography.labelSmall,
                color = AquaTeal
            )
            TextButton(
                onClick = {
                    val newBlock = DocBlock(type = DocBlockType.PARAGRAPH, text = "", order = blocks.size)
                    blocks.add(newBlock)
                    activeBlockIndex = blocks.lastIndex
                },
                modifier = Modifier.testTag("doc_add_block_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("Add Block")
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(blocks, key = { _, b -> b.id }) { idx, block ->
                val textStyle = when (block.type) {
                    DocBlockType.HEADING_1 -> MaterialTheme.typography.headlineSmall
                    DocBlockType.HEADING_2 -> MaterialTheme.typography.titleLarge
                    DocBlockType.HEADING_3 -> MaterialTheme.typography.titleMedium
                    else -> MaterialTheme.typography.bodyLarge
                }.copy(
                    fontWeight = if (block.bold || block.type == DocBlockType.HEADING_1) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (block.italic) FontStyle.Italic else FontStyle.Normal,
                    textDecoration = if (block.underline) TextDecoration.Underline else TextDecoration.None,
                    textAlign = when (block.align) {
                        DocTextAlign.CENTER -> TextAlign.Center
                        DocTextAlign.END -> TextAlign.End
                        DocTextAlign.START -> TextAlign.Start
                    }
                )
                val prefix = when (block.type) {
                    DocBlockType.BULLET -> "• "
                    DocBlockType.NUMBERED -> "${idx + 1}. "
                    else -> ""
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (prefix.isNotEmpty()) {
                        Text(prefix, color = ElectricIndigo, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 4.dp))
                    }
                    OutlinedTextField(
                        value = block.text,
                        onValueChange = { updatedText ->
                            activeBlockIndex = idx
                            blocks[idx] = block.copy(text = updatedText, updatedAtMs = System.currentTimeMillis())
                        },
                        textStyle = textStyle,
                        placeholder = { Text(if (block.type == DocBlockType.PARAGRAPH) "Write paragraph..." else block.type.label) },
                        modifier = Modifier.weight(1f).testTag("doc_block_input_$idx")
                    )
                    if (blocks.size > 1) {
                        IconButton(onClick = {
                            blocks.removeAt(idx)
                            activeBlockIndex = (idx - 1).coerceAtLeast(0)
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove block", tint = CoralRose)
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}
