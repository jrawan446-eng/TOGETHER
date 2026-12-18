package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowOutward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Title
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.WorkspaceRoom
import com.example.model.WorkspaceStroke
import com.example.model.WorkspaceTask
import com.example.ui.components.GlassCard
import com.example.ui.components.parseHexColorSafe
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.EmeraldLive
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private const val BOARD_BG_HEX = "#0D111D"

private val BOARD_COLORS = listOf(
    "#6366F1",
    "#14B8A6",
    "#F43F5E",
    "#F59E0B",
    "#FFFFFF"
)

private data class WhiteboardTool(
    val id: String,
    val label: String,
    val icon: ImageVector
)

private val WHITEBOARD_TOOLS = listOf(
    WhiteboardTool("PEN", "Pen", Icons.Default.Draw),
    WhiteboardTool("ERASER", "Eraser", Icons.Default.CleaningServices),
    WhiteboardTool("LINE", "Line", Icons.Default.HorizontalRule),
    WhiteboardTool("ARROW", "Arrow", Icons.Default.ArrowOutward),
    WhiteboardTool("RECT", "Rect", Icons.Default.CropSquare),
    WhiteboardTool("CIRCLE", "Circle", Icons.Default.RadioButtonUnchecked),
    WhiteboardTool("TEXT", "Text", Icons.Default.Title)
)

@Composable
fun WorkspaceScreen(
    workspace: WorkspaceRoom,
    tasks: List<WorkspaceTask>,
    strokes: List<WorkspaceStroke>,
    canRedo: Boolean = false,
    syncStatusText: String = "${workspace.memberUids.size} collaborator(s) • E2EE P2P Sync Live",
    onBack: () -> Unit,
    onSaveNotes: (String) -> Unit,
    onSaveLinks: (String) -> Unit,
    onAddTask: (String, String) -> Unit,
    onToggleTask: (WorkspaceTask) -> Unit,
    onAddStroke: (String, String, Double) -> Unit,
    onAddToolOp: (toolType: String, encoded: String, hex: String, width: Double, textContent: String) -> Unit = { _, encoded, hex, width, _ ->
        onAddStroke(encoded, hex, width)
    },
    onUndo: () -> Unit = {},
    onRedo: () -> Unit = {},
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
                        Text(
                            workspace.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = syncStatusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldLive,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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
                canUndo = strokes.isNotEmpty(),
                canRedo = canRedo,
                onAddToolOp = onAddToolOp,
                onUndo = onUndo,
                onRedo = onRedo,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhiteboardTab(
    strokes: List<WorkspaceStroke>,
    canUndo: Boolean,
    canRedo: Boolean,
    onAddToolOp: (String, String, String, Double, String) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClearBoard: () -> Unit
) {
    var selectedTool by remember { mutableStateOf("PEN") }
    var selectedColor by remember { mutableStateOf(BOARD_COLORS.first()) }
    var strokeWidth by remember { mutableFloatStateOf(7f) }
    val activePoints = remember { mutableStateListOf<Offset>() }
    var pendingTextAnchor by remember { mutableStateOf<Offset?>(null) }
    var textInputDraft by remember { mutableStateOf("") }
    val textMeasurer = rememberTextMeasurer()

    if (pendingTextAnchor != null) {
        val anchor = pendingTextAnchor!!
        AlertDialog(
            onDismissRequest = {
                pendingTextAnchor = null
                textInputDraft = ""
            },
            title = { Text("Add Label to Whiteboard") },
            text = {
                OutlinedTextField(
                    value = textInputDraft,
                    onValueChange = { textInputDraft = it.take(80) },
                    placeholder = { Text("Type text label...") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("workspace_text_tool_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (textInputDraft.isNotBlank()) {
                            val encoded = "${"%.4f".format(anchor.x)},${"%.4f".format(anchor.y)}"
                            onAddToolOp("TEXT", encoded, selectedColor, strokeWidth.toDouble(), textInputDraft.trim())
                        }
                        pendingTextAnchor = null
                        textInputDraft = ""
                    },
                    modifier = Modifier.testTag("workspace_text_tool_confirm")
                ) {
                    Text("Place")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingTextAnchor = null
                    textInputDraft = ""
                }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Tool Bar: Pen, Eraser, Line, Arrow, Rect, Circle, Text
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.testTag("workspace_tool_row")
        ) {
            items(WHITEBOARD_TOOLS) { tool ->
                FilterChip(
                    selected = selectedTool == tool.id,
                    onClick = { selectedTool = tool.id },
                    leadingIcon = { Icon(tool.icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text(tool.label) },
                    modifier = Modifier.testTag("workspace_tool_${tool.id.lowercase()}")
                )
            }
        }

        // Color + Undo/Redo/Clear Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(BOARD_COLORS) { hex ->
                    val c = parseHexColorSafe(hex)
                    IconButton(onClick = {
                        selectedColor = hex
                        if (selectedTool == "ERASER") selectedTool = "PEN"
                    }) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(c)
                                .then(
                                    if (selectedColor == hex && selectedTool != "ERASER") {
                                        Modifier.border(2.5.dp, AquaTeal, CircleShape)
                                    } else Modifier
                                )
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onUndo,
                    enabled = canUndo,
                    modifier = Modifier.testTag("workspace_undo_button")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Undo,
                        contentDescription = "Undo",
                        tint = if (canUndo) AquaTeal else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    )
                }
                IconButton(
                    onClick = onRedo,
                    enabled = canRedo,
                    modifier = Modifier.testTag("workspace_redo_button")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Redo,
                        contentDescription = "Redo",
                        tint = if (canRedo) AquaTeal else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    )
                }
                IconButton(
                    onClick = onClearBoard,
                    modifier = Modifier.testTag("workspace_clear_board_button")
                ) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = "Clear whiteboard", tint = CoralRose)
                }
            }
        }

        // Stroke thickness chips
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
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
                .background(parseHexColorSafe(BOARD_BG_HEX))
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(selectedTool, selectedColor, strokeWidth) {
                        if (selectedTool == "TEXT") {
                            detectTapGestures { tap ->
                                pendingTextAnchor = Offset(
                                    (tap.x / size.width.coerceAtLeast(1)).coerceIn(0.05f, 0.9f),
                                    (tap.y / size.height.coerceAtLeast(1)).coerceIn(0.05f, 0.92f)
                                )
                            }
                        } else {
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
                                    val norm = Offset(
                                        (p.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                        (p.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    )
                                    if (selectedTool in setOf("LINE", "ARROW", "RECT", "CIRCLE") && activePoints.size >= 2) {
                                        activePoints[1] = norm
                                    } else {
                                        activePoints.add(norm)
                                    }
                                },
                                onDragEnd = {
                                    if (activePoints.size >= 2) {
                                        val effectiveColor = if (selectedTool == "ERASER") BOARD_BG_HEX else selectedColor
                                        val effectiveWidth = if (selectedTool == "ERASER") (strokeWidth * 2.5f) else strokeWidth
                                        val encoded = if (selectedTool in setOf("LINE", "ARROW", "RECT", "CIRCLE")) {
                                            val first = activePoints.first()
                                            val last = activePoints.last()
                                            "${"%.4f".format(first.x)},${"%.4f".format(first.y)};${"%.4f".format(last.x)},${"%.4f".format(last.y)}"
                                        } else {
                                            activePoints.joinToString(";") {
                                                "${"%.4f".format(it.x)},${"%.4f".format(it.y)}"
                                            }
                                        }
                                        onAddToolOp(selectedTool, encoded, effectiveColor, effectiveWidth.toDouble(), "")
                                    }
                                    activePoints.clear()
                                }
                            )
                        }
                    }
            ) {
                strokes.filter { !it.erased }.forEach { st ->
                    val pts = parseNormalizedPoints(st.pointsEncoded, size.width, size.height)
                    val color = if (st.toolType == "ERASER") parseHexColorSafe(BOARD_BG_HEX) else parseHexColorSafe(st.colorHex)
                    drawWorkspaceOpShape(
                        toolType = st.toolType,
                        pts = pts,
                        color = color,
                        strokeWidth = st.strokeWidth.toFloat(),
                        textContent = st.textContent,
                        textMeasurer = textMeasurer
                    )
                }

                if (activePoints.size >= 2) {
                    val previewPts = activePoints.map { Offset(it.x * size.width, it.y * size.height) }
                    val color = if (selectedTool == "ERASER") parseHexColorSafe(BOARD_BG_HEX) else parseHexColorSafe(selectedColor)
                    val width = if (selectedTool == "ERASER") strokeWidth * 2.5f else strokeWidth
                    drawWorkspaceOpShape(
                        toolType = selectedTool,
                        pts = previewPts,
                        color = color,
                        strokeWidth = width,
                        textContent = "",
                        textMeasurer = textMeasurer
                    )
                }
            }

            if (strokes.none { !it.erased } && activePoints.isEmpty()) {
                Text(
                    text = "Draw shapes, arrows, notes, or freehand — synchronized simultaneously via CRDT P2P",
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

private fun parseNormalizedPoints(encoded: String, width: Float, height: Float): List<Offset> =
    encoded.split(";").mapNotNull { token ->
        val xy = token.split(",")
        if (xy.size == 2) {
            val x = xy[0].toFloatOrNull()
            val y = xy[1].toFloatOrNull()
            if (x != null && y != null) Offset(x * width, y * height) else null
        } else null
    }

private fun DrawScope.drawWorkspaceOpShape(
    toolType: String,
    pts: List<Offset>,
    color: Color,
    strokeWidth: Float,
    textContent: String,
    textMeasurer: TextMeasurer
) {
    if (pts.isEmpty()) return
    when (toolType) {
        "TEXT" -> {
            if (textContent.isNotBlank()) {
                val measured = textMeasurer.measure(
                    text = textContent,
                    style = TextStyle(
                        color = color,
                        fontSize = (12f + strokeWidth * 0.8f).sp,
                        fontWeight = FontWeight.SemiBold
                    )
                )
                drawText(measured, topLeft = pts.first())
            }
        }
        "LINE" -> if (pts.size >= 2) {
            drawLine(color = color, start = pts.first(), end = pts.last(), strokeWidth = strokeWidth, cap = StrokeCap.Round)
        }
        "ARROW" -> if (pts.size >= 2) {
            val start = pts.first()
            val end = pts.last()
            drawLine(color = color, start = start, end = end, strokeWidth = strokeWidth, cap = StrokeCap.Round)
            val angle = atan2((end.y - start.y).toDouble(), (end.x - start.x).toDouble())
            val headLen = (18f + strokeWidth).toDouble()
            val wing1 = Offset(
                (end.x - headLen * cos(angle - 0.45)).toFloat(),
                (end.y - headLen * sin(angle - 0.45)).toFloat()
            )
            val wing2 = Offset(
                (end.x - headLen * cos(angle + 0.45)).toFloat(),
                (end.y - headLen * sin(angle + 0.45)).toFloat()
            )
            drawLine(color = color, start = end, end = wing1, strokeWidth = strokeWidth, cap = StrokeCap.Round)
            drawLine(color = color, start = end, end = wing2, strokeWidth = strokeWidth, cap = StrokeCap.Round)
        }
        "RECT" -> if (pts.size >= 2) {
            val p1 = pts.first()
            val p2 = pts.last()
            val topLeft = Offset(minOf(p1.x, p2.x), minOf(p1.y, p2.y))
            val boxSize = Size(abs(p2.x - p1.x), abs(p2.y - p1.y))
            drawRect(color = color, topLeft = topLeft, size = boxSize, style = Stroke(width = strokeWidth, join = StrokeJoin.Round))
        }
        "CIRCLE" -> if (pts.size >= 2) {
            val p1 = pts.first()
            val p2 = pts.last()
            val radius = hypot((p2.x - p1.x).toDouble(), (p2.y - p1.y).toDouble()).toFloat()
            drawCircle(color = color, radius = radius, center = p1, style = Stroke(width = strokeWidth))
        }
        else -> if (pts.size >= 2) {
            val path = Path().apply {
                moveTo(pts.first().x, pts.first().y)
                pts.drop(1).forEach { lineTo(it.x, it.y) }
            }
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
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
