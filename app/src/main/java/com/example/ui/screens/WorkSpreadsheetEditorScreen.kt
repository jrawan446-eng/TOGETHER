package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.CellFormat
import com.example.core.SpreadsheetData
import com.example.core.SpreadsheetFormulaEngine
import com.example.data.local.DocVersionEntity
import com.example.data.local.WorkSpreadsheetEntity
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
fun WorkSpreadsheetEditorScreen(
    spreadsheet: WorkSpreadsheetEntity,
    versions: List<DocVersionEntity>,
    contacts: List<ContactEntry>,
    activeMeetingTitle: String?,
    onBack: () -> Unit,
    onSave: (title: String, data: SpreadsheetData, createSnapshot: Boolean) -> Unit,
    onShareMembers: (List<String>) -> Unit,
    onReturnToMeeting: () -> Unit,
    googleAccessToken: String = "",
    googleSyncBusy: Boolean = false,
    onPullGoogleSheet: (spreadsheetIdOrUrl: String, range: String, token: String) -> Unit = { _, _, _ -> },
    onPushGoogleSheet: (currentData: SpreadsheetData, spreadsheetIdOrUrl: String, range: String, token: String) -> Unit = { _, _, _, _ -> }
) {
    BackHandler(onBack = onBack)

    var title by remember(spreadsheet.id) { mutableStateOf(spreadsheet.title) }
    var sheet by remember(spreadsheet.id) { mutableStateOf(SpreadsheetData.fromJson(spreadsheet.sheetJson)) }
    var isDirty by remember(spreadsheet.id) { mutableStateOf(false) }
    var selectedCell by remember(spreadsheet.id) { mutableStateOf("A1") }
    var formulaDraft by remember(spreadsheet.id, selectedCell) { mutableStateOf(sheet.cells[selectedCell].orEmpty()) }
    var showHistory by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
    var showGoogleSheets by remember { mutableStateOf(false) }

    // Merge incoming collaborator updates live without losing unsaved local cell edits.
    LaunchedEffect(spreadsheet.sheetJson, spreadsheet.updatedAtMs, spreadsheet.title) {
        val incoming = SpreadsheetData.fromJson(spreadsheet.sheetJson)
        val merged = SpreadsheetData.mergeLww(sheet, incoming)
        if (merged.toJsonString() != sheet.toJsonString()) {
            sheet = merged
        }
        if (!isDirty && spreadsheet.title.isNotBlank() && spreadsheet.title != title) {
            title = spreadsheet.title
        }
    }

    LaunchedEffect(selectedCell, sheet.cells[selectedCell]) {
        formulaDraft = sheet.cells[selectedCell].orEmpty()
    }

    // Only auto-save when the user actually edited something (prevents opening from overwriting remote changes).
    LaunchedEffect(title, sheet, isDirty) {
        if (!isDirty) return@LaunchedEffect
        delay(900L)
        onSave(title, sheet, false)
        isDirty = false
    }

    if (showHistory) {
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title = { Text("Spreadsheet History (${versions.size})") },
            text = {
                if (versions.isEmpty()) {
                    Text("No snapshots saved yet. Tap Save to create one.")
                } else {
                    LazyColumn(modifier = Modifier.height(220.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(versions) { _, ver ->
                            Surface(
                                onClick = {
                                    sheet = SpreadsheetData.fromJson(ver.snapshotJson)
                                    showHistory = false
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                    Text("v${ver.versionNumber} • ${ver.authorName}", style = MaterialTheme.typography.titleSmall)
                                    Text(ver.summary, style = MaterialTheme.typography.labelSmall, color = EmeraldLive)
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
        val selected = remember(spreadsheet.memberUidsCsv) {
            mutableStateListOf<String>().apply { addAll(spreadsheet.memberUidsCsv.fromCsv()) }
        }
        AlertDialog(
            onDismissRequest = { showShare = false },
            title = { Text("Share Spreadsheet") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Collaborate live via E2EE P2P sync:", style = MaterialTheme.typography.bodySmall)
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

    if (showGoogleSheets) {
        var gsId by remember(spreadsheet.googleSpreadsheetId) { mutableStateOf(spreadsheet.googleSpreadsheetId) }
        var gsRange by remember(spreadsheet.googleSheetRange) { mutableStateOf(spreadsheet.googleSheetRange.ifBlank { "Sheet1!A1:Z100" }) }
        var gsToken by remember(googleAccessToken) { mutableStateOf(googleAccessToken) }
        AlertDialog(
            onDismissRequest = { showGoogleSheets = false },
            title = { Text("Google Sheets Sync (API v4)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val statusColor = when (spreadsheet.syncStatus) {
                        "SYNCED_GOOGLE_SHEETS" -> EmeraldLive
                        "GOOGLE_AUTH_REQUIRED", "SYNC_ERROR" -> CoralRose
                        else -> AmberGold
                    }
                    Surface(shape = RoundedCornerShape(8.dp), color = statusColor.copy(alpha = 0.14f), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text("Status: ${spreadsheet.syncStatus}", style = MaterialTheme.typography.labelMedium, color = statusColor, fontWeight = FontWeight.Bold)
                            Text(
                                text = spreadsheet.googleSyncError.ifBlank {
                                    if (spreadsheet.syncStatus == "SYNCED_GOOGLE_SHEETS") "Changes verified synced with Google Sheets."
                                    else "Changes remain local/cloud until OAuth Sheets sync succeeds."
                                },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    OutlinedTextField(
                        value = gsId,
                        onValueChange = { gsId = it.trim() },
                        label = { Text("Google Spreadsheet ID or URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("gsheets_id_input")
                    )
                    OutlinedTextField(
                        value = gsRange,
                        onValueChange = { gsRange = it.trim() },
                        label = { Text("Cell Range (e.g. Sheet1!A1:Z100)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("gsheets_range_input")
                    )
                    OutlinedTextField(
                        value = gsToken,
                        onValueChange = { gsToken = it.trim() },
                        label = { Text("OAuth Bearer Token (scope: spreadsheets)") },
                        singleLine = true,
                        supportingText = { Text("Requires https://www.googleapis.com/auth/spreadsheets") },
                        modifier = Modifier.fillMaxWidth().testTag("gsheets_token_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onPullGoogleSheet(gsId, gsRange, gsToken) },
                            enabled = !googleSyncBusy && gsId.isNotBlank(),
                            modifier = Modifier.weight(1f).testTag("gsheets_pull_button")
                        ) {
                            Text(if (googleSyncBusy) "..." else "Pull")
                        }
                        Button(
                            onClick = { onPushGoogleSheet(sheet, gsId, gsRange, gsToken) },
                            enabled = !googleSyncBusy && gsId.isNotBlank(),
                            modifier = Modifier.weight(1f).testTag("gsheets_push_button")
                        ) {
                            Text(if (googleSyncBusy) "..." else "Push")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGoogleSheets = false }) { Text("Close") }
            }
        )
    }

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
                IconButton(onClick = onBack, modifier = Modifier.testTag("sheet_editor_back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it.take(80)
                        isDirty = true
                    },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("sheet_title_input")
                )
                IconButton(onClick = { showGoogleSheets = true }, modifier = Modifier.testTag("sheet_google_sync_button")) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Google Sheets sync",
                        tint = when (spreadsheet.syncStatus) {
                            "SYNCED_GOOGLE_SHEETS" -> EmeraldLive
                            "GOOGLE_AUTH_REQUIRED", "SYNC_ERROR" -> CoralRose
                            else -> AmberGold
                        }
                    )
                }
                IconButton(onClick = { showHistory = true }) {
                    Icon(Icons.Default.History, contentDescription = "Version history")
                }
                IconButton(onClick = { showShare = true }) {
                    Icon(Icons.Default.Share, contentDescription = "Share spreadsheet", tint = AquaTeal)
                }
                IconButton(onClick = {
                    onSave(title, sheet, true)
                    isDirty = false
                }, modifier = Modifier.testTag("sheet_save_button")) {
                    Icon(Icons.Default.Save, contentDescription = "Save snapshot", tint = EmeraldLive)
                }
            }
        }

        if (!activeMeetingTitle.isNullOrBlank()) {
            Surface(onClick = onReturnToMeeting, color = EmeraldLive.copy(alpha = 0.16f), modifier = Modifier.fillMaxWidth()) {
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

        // Formula Bar (fx)
        Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(shape = RoundedCornerShape(8.dp), color = ElectricIndigo.copy(alpha = 0.25f)) {
                    Text(selectedCell, style = MaterialTheme.typography.labelLarge, color = Color.White, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                }
                OutlinedTextField(
                    value = formulaDraft,
                    onValueChange = { next ->
                        formulaDraft = next
                        val now = System.currentTimeMillis()
                        val updatedCells = sheet.cells.toMutableMap()
                        if (next.isEmpty()) updatedCells.remove(selectedCell) else updatedCells[selectedCell] = next
                        val updatedCellTs = sheet.cellUpdatedAt.toMutableMap().apply { put(selectedCell, now) }
                        sheet = sheet.copy(cells = updatedCells, cellUpdatedAt = updatedCellTs, updatedAtMs = now)
                        isDirty = true
                    },
                    placeholder = { Text("Value or =SUM(A1:A5)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("sheet_formula_input")
                )
                IconButton(
                    onClick = {
                        val now = System.currentTimeMillis()
                        val curFmt = sheet.formats[selectedCell] ?: CellFormat()
                        val updatedFmt = sheet.formats.toMutableMap()
                        updatedFmt[selectedCell] = curFmt.copy(bold = !curFmt.bold)
                        val updatedFmtTs = sheet.formatUpdatedAt.toMutableMap().apply { put(selectedCell, now) }
                        sheet = sheet.copy(formats = updatedFmt, formatUpdatedAt = updatedFmtTs, updatedAtMs = now)
                        isDirty = true
                    },
                    modifier = Modifier.testTag("sheet_bold_button")
                ) {
                    Icon(
                        Icons.Default.FormatBold,
                        contentDescription = "Toggle bold",
                        tint = if (sheet.formats[selectedCell]?.bold == true) AmberGold else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Row/Col & Formula Helper Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("v${spreadsheet.versionNumber} • ${spreadsheet.syncStatus}", style = MaterialTheme.typography.labelSmall, color = AquaTeal)
            TextButton(onClick = {
                sheet = sheet.copy(rows = (sheet.rows + 1).coerceAtMost(50), updatedAtMs = System.currentTimeMillis())
                isDirty = true
            }, modifier = Modifier.testTag("sheet_add_row")) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp)); Text("Row")
            }
            TextButton(onClick = {
                val nextRows = (sheet.rows - 1).coerceAtLeast(3)
                val now = System.currentTimeMillis()
                val prunedCells = sheet.cells.filterKeys { key ->
                    val rowIdx = SpreadsheetFormulaEngine.parseCellCoord(key)?.first ?: 0
                    rowIdx < nextRows
                }
                sheet = sheet.copy(rows = nextRows, cells = prunedCells, updatedAtMs = now)
                isDirty = true
            }) {
                Icon(Icons.Default.Remove, contentDescription = null, modifier = Modifier.size(16.dp)); Text("Row")
            }
            TextButton(onClick = {
                sheet = sheet.copy(cols = (sheet.cols + 1).coerceAtMost(15), updatedAtMs = System.currentTimeMillis())
                isDirty = true
            }, modifier = Modifier.testTag("sheet_add_col")) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp)); Text("Col")
            }
            TextButton(onClick = {
                val nextCols = (sheet.cols - 1).coerceAtLeast(2)
                val now = System.currentTimeMillis()
                val prunedCells = sheet.cells.filterKeys { key ->
                    val colIdx = SpreadsheetFormulaEngine.parseCellCoord(key)?.second ?: 0
                    colIdx < nextCols
                }
                sheet = sheet.copy(cols = nextCols, cells = prunedCells, updatedAtMs = now)
                isDirty = true
            }) {
                Icon(Icons.Default.Remove, contentDescription = null, modifier = Modifier.size(16.dp)); Text("Col")
            }
        }

        // Grid
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Column {
                // Header Row
                Row {
                    Box(modifier = Modifier.width(44.dp).height(34.dp))
                    for (c in 0 until sheet.cols) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                            modifier = Modifier.width(96.dp).height(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(SpreadsheetFormulaEngine.colIndexToLetter(c), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                // Data Rows
                for (r in 0 until sheet.rows) {
                    Row {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                            modifier = Modifier.width(44.dp).height(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("${r + 1}", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        for (c in 0 until sheet.cols) {
                            val key = SpreadsheetFormulaEngine.cellKey(r, c)
                            val isSelected = selectedCell == key
                            val displayVal = remember(key, sheet.cells) {
                                SpreadsheetFormulaEngine.evaluateDisplay(key, sheet.cells)
                            }
                            val fmt = sheet.formats[key]
                            Surface(
                                color = if (isSelected) ElectricIndigo.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(if (isSelected) 1.5.dp else 0.5.dp, if (isSelected) AquaTeal else MaterialTheme.colorScheme.outline.copy(alpha = 0.26f)),
                                modifier = Modifier
                                    .width(96.dp)
                                    .height(48.dp)
                                    .clickable { selectedCell = key }
                                    .testTag("sheet_cell_$key")
                            ) {
                                Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.padding(horizontal = 6.dp)) {
                                    Text(
                                        text = displayVal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (fmt?.bold == true) FontWeight.Bold else FontWeight.Normal,
                                        color = if (displayVal.startsWith("#")) AmberGold else MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
