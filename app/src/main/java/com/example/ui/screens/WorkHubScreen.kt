package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.UiState
import com.example.data.local.BusinessProfileEntity
import com.example.data.local.WorkDocumentEntity
import com.example.data.local.WorkSpreadsheetEntity
import com.example.data.local.WorkspaceFileEntity
import com.example.model.ContactEntry
import com.example.model.WorkspaceRoom
import com.example.ui.components.GlassCard
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive

@Composable
fun WorkHubScreen(
    businessProfile: BusinessProfileEntity?,
    documents: List<WorkDocumentEntity>,
    spreadsheets: List<WorkSpreadsheetEntity>,
    files: List<WorkspaceFileEntity>,
    workspacesState: UiState<List<WorkspaceRoom>>,
    contacts: List<ContactEntry>,
    onSaveBusinessProfile: (company: String, industry: String, website: String, email: String, desc: String) -> Unit,
    onCreateDocument: (String) -> Unit,
    onOpenDocument: (String) -> Unit,
    onDeleteDocument: (String) -> Unit,
    onCreateSpreadsheet: (String) -> Unit,
    onOpenSpreadsheet: (String) -> Unit,
    onDeleteSpreadsheet: (String) -> Unit,
    onUploadFile: (Uri, String) -> Unit,
    onRenameFile: (WorkspaceFileEntity, String) -> Unit,
    onDeleteFile: (WorkspaceFileEntity) -> Unit,
    onCreateWorkspace: (String, List<String>) -> Unit,
    onOpenWorkspace: (String) -> Unit,
    onStartTeamMeeting: () -> Unit
) {
    var showBusinessDialog by remember { mutableStateOf(false) }
    var showNewDocDialog by remember { mutableStateOf(false) }
    var showNewSheetDialog by remember { mutableStateOf(false) }
    var renameTargetFile by remember { mutableStateOf<WorkspaceFileEntity?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onUploadFile(uri, "General")
    }

    if (showBusinessDialog) {
        var company by remember { mutableStateOf(businessProfile?.companyName.orEmpty()) }
        var industry by remember { mutableStateOf(businessProfile?.industry.orEmpty()) }
        var website by remember { mutableStateOf(businessProfile?.website.orEmpty()) }
        var email by remember { mutableStateOf(businessProfile?.contactEmail.orEmpty()) }
        var desc by remember { mutableStateOf(businessProfile?.description.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showBusinessDialog = false },
            title = { Text("Business Profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = company, onValueChange = { company = it.take(80) }, label = { Text("Company / Team Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = industry, onValueChange = { industry = it.take(60) }, label = { Text("Industry") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = website, onValueChange = { website = it.take(160) }, label = { Text("Website") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = email, onValueChange = { email = it.take(120) }, label = { Text("Work Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = desc, onValueChange = { desc = it.take(300) }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    showBusinessDialog = false
                    onSaveBusinessProfile(company, industry, website, email, desc)
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showBusinessDialog = false }) { Text("Cancel") } }
        )
    }

    if (showNewDocDialog) {
        var title by remember { mutableStateOf("Project Brief") }
        AlertDialog(
            onDismissRequest = { showNewDocDialog = false },
            title = { Text("New Word Document") },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text("Document Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("work_new_doc_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showNewDocDialog = false
                        onCreateDocument(title)
                    },
                    modifier = Modifier.testTag("work_confirm_new_doc")
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewDocDialog = false }) { Text("Cancel") } }
        )
    }

    if (showNewSheetDialog) {
        var title by remember { mutableStateOf("Team Budget") }
        AlertDialog(
            onDismissRequest = { showNewSheetDialog = false },
            title = { Text("New Spreadsheet") },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text("Spreadsheet Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("work_new_sheet_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showNewSheetDialog = false
                        onCreateSpreadsheet(title)
                    },
                    modifier = Modifier.testTag("work_confirm_new_sheet")
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewSheetDialog = false }) { Text("Cancel") } }
        )
    }

    renameTargetFile?.let { file ->
        var newName by remember { mutableStateOf(file.fileName) }
        AlertDialog(
            onDismissRequest = { renameTargetFile = null },
            title = { Text("Rename File") },
            text = {
                OutlinedTextField(value = newName, onValueChange = { newName = it.take(80) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                Button(onClick = {
                    renameTargetFile = null
                    onRenameFile(file, newName)
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameTargetFile = null }) { Text("Cancel") } }
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Column {
                Text("Together Work", style = MaterialTheme.typography.headlineLarge)
                Text(
                    text = "Business profiles, Word docs, Excel sheets, files & team video meetings",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Business Profile Card
        item {
            GlassCard(
                accentBorder = ElectricIndigo.copy(alpha = 0.45f),
                onClick = { showBusinessDialog = true },
                modifier = Modifier.testTag("work_business_profile_card")
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Business, contentDescription = null, tint = ElectricIndigo, modifier = Modifier.size(30.dp))
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = businessProfile?.companyName?.ifBlank { "Set Up Business Profile" } ?: "Set Up Business Profile",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = businessProfile?.let { listOf(it.industry, it.contactEmail).filter(String::isNotBlank).joinToString(" • ").ifBlank { "Tap to configure workspace identity" } }
                                ?: "Tap to add company name, industry & email",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(Icons.Default.Edit, contentDescription = "Edit business profile", tint = AquaTeal)
                }
            }
        }

        // Quick Actions Row
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkQuickButton("New Doc", Icons.Default.Description, ElectricIndigo, Modifier.weight(1f).testTag("work_new_doc_button")) {
                    showNewDocDialog = true
                }
                WorkQuickButton("New Sheet", Icons.Default.GridOn, EmeraldLive, Modifier.weight(1f).testTag("work_new_sheet_button")) {
                    showNewSheetDialog = true
                }
                WorkQuickButton("Meeting", Icons.Default.VideoCall, AmberGold, Modifier.weight(1f).testTag("work_start_meeting_button")) {
                    onStartTeamMeeting()
                }
            }
        }

        // Word Documents Section
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Word Documents (${documents.size})", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { showNewDocDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("Doc")
                }
            }
        }
        if (documents.isEmpty()) {
            item {
                GlassCard(onClick = { showNewDocDialog = true }) {
                    Text("Create a formatted Word document with headings, lists, bold/italic/underline & alignment.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            items(documents, key = { "doc_${it.id}" }) { doc ->
                GlassCard(onClick = { onOpenDocument(doc.id) }, modifier = Modifier.testTag("work_doc_card_${doc.id}")) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Description, contentDescription = null, tint = ElectricIndigo, modifier = Modifier.size(28.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(doc.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("v${doc.versionNumber} • ${doc.syncStatus}", style = MaterialTheme.typography.labelSmall, color = AquaTeal)
                        }
                        IconButton(onClick = { onDeleteDocument(doc.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete document", tint = CoralRose)
                        }
                    }
                }
            }
        }

        // Spreadsheets Section
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Spreadsheets (${spreadsheets.size})", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { showNewSheetDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("Sheet")
                }
            }
        }
        if (spreadsheets.isEmpty()) {
            item {
                GlassCard(onClick = { showNewSheetDialog = true }) {
                    Text("Create an Excel-style spreadsheet with SUM, AVERAGE, MIN, MAX & COUNT formulas.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            items(spreadsheets, key = { "sht_${it.id}" }) { sheet ->
                GlassCard(onClick = { onOpenSpreadsheet(sheet.id) }, modifier = Modifier.testTag("work_sheet_card_${sheet.id}")) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.GridOn, contentDescription = null, tint = EmeraldLive, modifier = Modifier.size(28.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sheet.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("v${sheet.versionNumber} • ${sheet.syncStatus}", style = MaterialTheme.typography.labelSmall, color = EmeraldLive)
                        }
                        IconButton(onClick = { onDeleteSpreadsheet(sheet.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete spreadsheet", tint = CoralRose)
                        }
                    }
                }
            }
        }

        // Shared Files Section
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Shared Files (${files.size})", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    modifier = Modifier.height(48.dp).testTag("work_upload_file_button")
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Upload")
                }
            }
        }
        items(files, key = { "wf_${it.id}" }) { file ->
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Folder, contentDescription = null, tint = AmberGold, modifier = Modifier.size(26.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(file.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${file.folderName} • ${file.sizeBytes / 1024} KB", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { renameTargetFile = file }) {
                        Icon(Icons.Default.Edit, contentDescription = "Rename file")
                    }
                    IconButton(onClick = { onDeleteFile(file) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete file", tint = CoralRose)
                    }
                }
            }
        }

        // Whiteboard Workspaces
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Whiteboard Studios", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { onCreateWorkspace("Team Sprint", contacts.take(3).map { it.contactUid }) }) {
                    Icon(Icons.Default.Draw, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New Board")
                }
            }
        }
        if (workspacesState is UiState.Success) {
            items(workspacesState.data, key = { "ws_work_${it.id}" }) { ws ->
                GlassCard(onClick = { onOpenWorkspace(ws.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Draw, contentDescription = null, tint = AquaTeal, modifier = Modifier.size(26.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ws.title, style = MaterialTheme.typography.titleSmall)
                            Text("${ws.memberUids.size} collaborator(s)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("Open", color = AquaTeal, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
private fun WorkQuickButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = accent.copy(alpha = 0.14f),
        border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
        modifier = modifier
    ) {
        Box(modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(22.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
