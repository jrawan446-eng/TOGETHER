package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.model.WorkspaceRoom
import com.example.model.WorkspaceStroke
import com.example.model.WorkspaceTask
import com.example.ui.components.GlassCard
import com.example.ui.components.parseHexColorSafe
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive

private val BOARD_COLORS = listOf(
    "#6366F1",
    "#14B8A6",
    "#F43F5E",
    "#F59E0B",
    "#FFFFFF"
)

@Composable
fun WorkspaceScreen(
    workspace: WorkspaceRoom,
    tasks: List<WorkspaceTask>,
    strokes: List<WorkspaceStroke>,
    onBack: () -> Unit,
    onSaveNotes: (String) -> Unit,
    onSaveLinks: (String) -> Unit,
    onAddTask: (String, String) -> Unit,
    onToggleTask: (WorkspaceTask) -> Unit,
    onAddStroke: (String, String, Double) -> Unit,
    onClearBoard: () -> Unit,
    onSummarizeWithAi: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    var selectedTab by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Header
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("workspace_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(workspace.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${workspace.memberUids.size} collaborator(s) • Live Firestore sync",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldLive
                        )
                    }
                    TextButton(
                        onClick = {
                            val taskSummary = tasks.joinToString("\n") {
                                "- [${if (it.completed) "x" else " "}] ${it.title} (${it.priority})"
                            }
                            onSummarizeWithAi(
                                "Summarize and organize next steps for workspace '${workspace.title}':\n\nNotes:\n${workspace.sharedNotes}\n\nTasks:\n$taskSummary"
                            )
                        },
                        modifier = Modifier.testTag("workspace_ai_summarize_button")
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color(0xFFC084FC), modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("AI Brief", color = Color(0xFFC084FC))
                    }
                }

                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Whiteboard") },
                        modifier = Modifier.testTag("workspace_tab_whiteboard")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Notes & Links") },
                        modifier = Modifier.testTag("workspace_tab_notes")
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = { Text("Tasks (${tasks.size})") },
                        modifier = Modifier.testTag("workspace_tab_tasks")
                    )
                }
            }
        }

        when (selectedTab) {
            0 -> WhiteboardTab(
                strokes = strokes,
                onAddStroke = onAddStroke,
                onClearBoard = onClearBoard
            )
            1 -> NotesAndLinksTab(
                workspace = workspace,
                onSaveNotes = onSaveNotes,
                onSaveLinks = onSaveLinks
            )
            else -> TasksTab(
                tasks = tasks,
                onAddTask = onAddTask,
                onToggleTask = onToggleTask
            )
        }
    }
}

@Composable
private fun WhiteboardTab(
    strokes: List<WorkspaceStroke>,
    onAddStroke: (String, String, Double) -> Unit,
    onClearBoard: () -> Unit
) {
    var selectedColor by remember { mutableStateOf(BOARD_COLORS.first()) }
    var strokeWidth by remember { mutableFloatStateOf(7f) }
    val activePoints = remember { mutableStateListOf<Offset>() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(BOARD_COLORS) { hex ->
                    val c = parseHexColorSafe(hex)
                    Surface(
                        onClick = { selectedColor = hex },
                        shape = CircleShape,
                        color = c,
                        border = if (selectedColor == hex) {
                            androidx.compose.foundation.BorderStroke(2.5.dp, AquaTeal)
                        } else null,
                        modifier = Modifier.size(48.dp)
                    ) {}
                }
            }
            IconButton(
                onClick = onClearBoard,
                modifier = Modifier.testTag("workspace_clear_board_button")
            ) {
                Icon(Icons.Default.DeleteSweep, contentDescription = "Clear whiteboard", tint = CoralRose)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(4f to "Fine", 7f to "Medium", 13f to "Bold").forEach { (width, label) ->
                FilterChip(
                    selected = strokeWidth == width,
                    onClick = { strokeWidth = width },
                    label = { Text(label) }
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF0D111D))
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(selectedColor, strokeWidth) {
                        detectDragGestures(
                            onDragStart = { start ->
                                activePoints.clear()
                                activePoints.add(
                                    Offset(
                                        (start.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                        (start.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    )
                                )
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val p = change.position
                                activePoints.add(
                                    Offset(
                                        (p.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                        (p.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    )
                                )
                            },
                            onDragEnd = {
                                if (activePoints.size >= 2) {
                                    val encoded = activePoints.joinToString(";") {
                                        "${"%.4f".format(it.x)},${"%.4f".format(it.y)}"
                                    }
                                    onAddStroke(encoded, selectedColor, strokeWidth.toDouble())
                                }
                                activePoints.clear()
                            }
                        )
                    }
            ) {
                strokes.forEach { st ->
                    val pts = st.pointsEncoded.split(";").mapNotNull { token ->
                        val xy = token.split(",")
                        if (xy.size == 2) {
                            val x = xy[0].toFloatOrNull()
                            val y = xy[1].toFloatOrNull()
                            if (x != null && y != null) Offset(x * size.width, y * size.height) else null
                        } else null
                    }
                    if (pts.size >= 2) {
                        val path = Path().apply {
                            moveTo(pts.first().x, pts.first().y)
                            pts.drop(1).forEach { lineTo(it.x, it.y) }
                        }
                        drawPath(
                            path = path,
                            color = parseHexColorSafe(st.colorHex),
                            style = Stroke(
                                width = st.strokeWidth.toFloat(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }
                }

                if (activePoints.size >= 2) {
                    val path = Path().apply {
                        moveTo(activePoints.first().x * size.width, activePoints.first().y * size.height)
                        activePoints.drop(1).forEach { lineTo(it.x * size.width, it.y * size.height) }
                    }
                    drawPath(
                        path = path,
                        color = parseHexColorSafe(selectedColor),
                        style = Stroke(
                            width = strokeWidth,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }

            if (strokes.isEmpty() && activePoints.isEmpty()) {
                Text(
                    text = "Draw freely — strokes sync to all workspace collaborators in real time",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.5f),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                )
            }
        }
    }
}

@Composable
private fun NotesAndLinksTab(
    workspace: WorkspaceRoom,
    onSaveNotes: (String) -> Unit,
    onSaveLinks: (String) -> Unit
) {
    val context = LocalContext.current
    var notesDraft by remember(workspace.id) { mutableStateOf(workspace.sharedNotes) }
    var linksDraft by remember(workspace.id) { mutableStateOf(workspace.sharedLinks) }
    var dirtyNotes by remember { mutableStateOf(false) }

    LaunchedEffect(workspace.sharedNotes) {
        if (!dirtyNotes) {
            notesDraft = workspace.sharedNotes
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GlassCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Shared Document Notes", style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = {
                        dirtyNotes = false
                        onSaveNotes(notesDraft)
                    },
                    modifier = Modifier.testTag("workspace_save_notes_button")
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sync Notes")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = notesDraft,
                onValueChange = {
                    dirtyNotes = true
                    notesDraft = it
                },
                minLines = 8,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("workspace_notes_input")
            )
        }

        GlassCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Shared Project Links", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { onSaveLinks(linksDraft) }) {
                    Text("Save Links")
                }
            }
            OutlinedTextField(
                value = linksDraft,
                onValueChange = { linksDraft = it },
                placeholder = { Text("Paste https:// links (one per line)") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            val parsedLinks = remember(linksDraft) {
                linksDraft.lines()
                    .map { it.trim() }
                    .filter { it.startsWith("https://") || it.startsWith("http://") }
            }
            if (parsedLinks.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                parsedLinks.forEach { url ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }
                            }
                            .padding(vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Link, contentDescription = null, tint = AquaTeal, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(url, style = MaterialTheme.typography.bodySmall, color = AquaTeal)
                    }
                }
            }
        }
    }
}

@Composable
private fun TasksTab(
    tasks: List<WorkspaceTask>,
    onAddTask: (String, String) -> Unit,
    onToggleTask: (WorkspaceTask) -> Unit
) {
    var taskTitle by remember { mutableStateOf("") }
    var priority by remember { mutableStateOf("MEDIUM") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = taskTitle,
                    onValueChange = { taskTitle = it.take(160) },
                    placeholder = { Text("Add collaborative task...") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("workspace_task_input")
                )
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        if (taskTitle.isNotBlank()) {
                            onAddTask(taskTitle, priority)
                            taskTitle = ""
                        }
                    },
                    modifier = Modifier.testTag("workspace_add_task_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add task")
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("LOW", "MEDIUM", "HIGH").forEach { p ->
                    FilterChip(
                        selected = priority == p,
                        onClick = { priority = p },
                        label = { Text(p) }
                    )
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(tasks, key = { it.id }) { task ->
                val pColor = when (task.priority) {
                    "HIGH" -> CoralRose
                    "LOW" -> AquaTeal
                    else -> AmberGold
                }
                GlassCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = task.completed,
                            onCheckedChange = { onToggleTask(task) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = task.title,
                                style = MaterialTheme.typography.titleSmall,
                                textDecoration = if (task.completed) TextDecoration.LineThrough else null
                            )
                            Text(
                                text = "Added by ${task.assigneeName.ifBlank { "Member" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = pColor.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = task.priority,
                                style = MaterialTheme.typography.labelSmall,
                                color = pColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
