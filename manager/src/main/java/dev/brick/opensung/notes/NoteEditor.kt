package dev.brick.opensung.notes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brick.opensung.R
import kotlin.math.abs
import kotlin.math.max

/** What the pen does right now. */
private enum class Tool { PEN, HIGHLIGHTER, ERASER, LASSO }

private val INKS = listOf(
    0xFF1B1B1F.toInt(),
    0xFF1A73E8.toInt(),
    0xFFD93025.toInt(),
    0xFF188038.toInt(),
    0xFFF9AB00.toInt(),
    0xFF9334E6.toInt(),
)

private val HIGHLIGHTS = listOf(
    0xFFFFF176.toInt(),
    0xFFA5D6A7.toInt(),
    0xFF90CAF9.toInt(),
    0xFFF48FB1.toInt(),
)

/**
 * The editor, laid out like Samsung Notes: title and page controls at the top, the
 * page in the middle, tools along the bottom in the same order (pen, highlighter,
 * eraser, lasso, text, maths, pages), Material 3 throughout.
 *
 * Ink is stored in page fractions with the pressure of every sample, so a stroke keeps
 * its taper and a page can be re-rendered at any size without re-drawing it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    note: Note,
    onNoteChange: (Note) -> Unit,
    onBack: () -> Unit,
    onImportPdf: () -> Unit,
    onDelete: () -> Unit,
) {
    var pageIndex by remember(note.id) { mutableIntStateOf(0) }
    var tool by remember { mutableStateOf(Tool.PEN) }
    var ink by remember { mutableStateOf(INKS.first()) }
    var highlight by remember { mutableStateOf(HIGHLIGHTS.first()) }
    var width by remember { mutableFloatStateOf(0.0045f) }
    var livePoints by remember { mutableStateOf<List<InkPoint>>(emptyList()) }
    var selection by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var lassoRect by remember { mutableStateOf<Rect?>(null) }
    var undo by remember(note.id) { mutableStateOf<List<Pair<Int, Page>>>(emptyList()) }
    var redo by remember(note.id) { mutableStateOf<List<Pair<Int, Page>>>(emptyList()) }
    var menuOpen by remember { mutableStateOf(false) }
    var mathOpen by remember { mutableStateOf(false) }
    var textOpen by remember { mutableStateOf(false) }
    var templateOpen by remember { mutableStateOf(false) }
    var sizeOpen by remember { mutableStateOf(false) }
    var mathResult by remember { mutableStateOf<MathSolver.Result?>(null) }
    var mathInput by remember { mutableStateOf("") }

    val safeIndex = pageIndex.coerceIn(0, note.pages.lastIndex.coerceAtLeast(0))
    val page = note.pages.getOrElse(safeIndex) { Page() }

    fun commit(newPage: Page, record: Boolean = true) {
        if (record) {
            undo = (undo + (safeIndex to page)).takeLast(60)
            redo = emptyList()
        }
        selection = emptySet()
        onNoteChange(note.withPage(safeIndex, newPage))
    }

    fun replaceNote(newNote: Note) = onNoteChange(newNote)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    BasicTextField(
                        value = note.title,
                        onValueChange = { replaceNote(note.copy(title = it)) },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            if (note.title.isEmpty()) {
                                Text(
                                    text = "Untitled",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 18.sp,
                                )
                            }
                            inner()
                        },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            val last = undo.lastOrNull() ?: return@IconButton
                            undo = undo.dropLast(1)
                            redo = redo + (last.first to note.pages[last.first])
                            onNoteChange(note.withPage(last.first, last.second))
                            pageIndex = last.first
                        },
                        enabled = undo.isNotEmpty(),
                    ) {
                        Icon(painterResource(R.drawable.ic_undo), contentDescription = "Undo")
                    }
                    IconButton(
                        onClick = {
                            val next = redo.lastOrNull() ?: return@IconButton
                            redo = redo.dropLast(1)
                            undo = undo + (next.first to note.pages[next.first])
                            onNoteChange(note.withPage(next.first, next.second))
                            pageIndex = next.first
                        },
                        enabled = redo.isNotEmpty(),
                    ) {
                        Icon(painterResource(R.drawable.ic_redo), contentDescription = "Redo")
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(painterResource(R.drawable.ic_more), contentDescription = "More")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Page template") },
                                onClick = { menuOpen = false; templateOpen = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Page size") },
                                onClick = { menuOpen = false; sizeOpen = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Duplicate page") },
                                onClick = {
                                    menuOpen = false
                                    replaceNote(note.addPage(safeIndex, duplicate = true))
                                    pageIndex = safeIndex + 1
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Delete page") },
                                onClick = {
                                    menuOpen = false
                                    replaceNote(note.removePage(safeIndex))
                                    pageIndex = (safeIndex - 1).coerceAtLeast(0)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Open a PDF as pages") },
                                onClick = { menuOpen = false; onImportPdf() },
                            )
                            DropdownMenuItem(
                                text = { Text("Delete note") },
                                onClick = { menuOpen = false; onDelete() },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(bottom = 6.dp)) {
                    // colour row for the two ink tools
                    if (tool == Tool.PEN || tool == Tool.HIGHLIGHTER) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            (if (tool == Tool.PEN) INKS else HIGHLIGHTS).forEach { swatch ->
                                val selected = if (tool == Tool.PEN) ink == swatch else highlight == swatch
                                Box(
                                    Modifier
                                        .size(28.dp)
                                        .background(Color(swatch), MaterialTheme.shapes.large)
                                        .border(
                                            width = if (selected) 3.dp else 1.dp,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            },
                                            shape = MaterialTheme.shapes.large,
                                        )
                                        .pointerInput(swatch) {
                                            detectTapGestures {
                                                if (tool == Tool.PEN) ink = swatch else highlight = swatch
                                            }
                                        }
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            WidthButton(width, onWidth = { width = it })
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ToolButton(R.drawable.ic_pen, "Pen", tool == Tool.PEN) { tool = Tool.PEN }
                        ToolButton(R.drawable.ic_highlighter, "Highlighter", tool == Tool.HIGHLIGHTER) {
                            tool = Tool.HIGHLIGHTER
                        }
                        ToolButton(R.drawable.ic_eraser, "Eraser", tool == Tool.ERASER) {
                            tool = Tool.ERASER
                            selection = emptySet()
                        }
                        ToolButton(R.drawable.ic_lasso, "Select", tool == Tool.LASSO) {
                            tool = Tool.LASSO
                        }
                        ToolButton(R.drawable.ic_text, "Text", false) { textOpen = true }
                        ToolButton(R.drawable.ic_math, "Maths", false) {
                            mathOpen = true
                            mathResult = null
                        }
                        ToolButton(R.drawable.ic_page, "Add page", false) {
                            replaceNote(note.addPage(safeIndex))
                            pageIndex = safeIndex + 1
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { pageIndex = (safeIndex - 1).coerceAtLeast(0) },
                            enabled = safeIndex > 0,
                        ) {
                            Icon(painterResource(R.drawable.ic_left), contentDescription = "Previous page")
                        }
                        Text(
                            text = "${safeIndex + 1} / ${note.pages.size}",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        IconButton(
                            onClick = { pageIndex = (safeIndex + 1).coerceAtMost(note.pages.lastIndex) },
                            enabled = safeIndex < note.pages.lastIndex,
                        ) {
                            Icon(painterResource(R.drawable.ic_right), contentDescription = "Next page")
                        }
                        if (selection.isNotEmpty()) {
                            TextButton(onClick = {
                                commit(page.copy(strokes = page.strokes.filterIndexed { i, _ ->
                                    i !in selection
                                }))
                            }) {
                                Text("Delete ${selection.size}")
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            PageCanvas(
                page = page,
                ratio = note.pageSize.ratio,
                livePoints = livePoints,
                liveInk = if (tool == Tool.HIGHLIGHTER) highlight else ink,
                liveHighlighter = tool == Tool.HIGHLIGHTER,
                width = width,
                selection = selection,
                lassoRect = lassoRect,
                onStroke = { stroke ->
                    if (stroke.points.size > 1) {
                        commit(page.copy(strokes = page.strokes + stroke))
                    }
                },
                onLive = { livePoints = it },
                onErase = { point ->
                    val kept = page.strokes.filterNot { stroke -> stroke.near(point, 0.025f) }
                    if (kept.size != page.strokes.size) {
                        commit(page.copy(strokes = kept))
                    }
                },
                onLasso = { rect ->
                    lassoRect = rect
                },
                onLassoEnd = { rect ->
                    lassoRect = null
                    if (rect != null) {
                        selection = page.strokes.indices.filter { i ->
                            val bounds = page.strokes[i].bounds()
                            rect.overlaps(bounds)
                        }.toSet()
                    }
                },
            )
        }
    }

    if (templateOpen) {
        ChoiceDialog(
            title = "Page template",
            options = Template.entries.map { it.title },
            selected = Template.entries.indexOf(page.template),
            onPick = { index ->
                templateOpen = false
                commit(page.copy(template = Template.entries[index]))
            },
            onDismiss = { templateOpen = false },
        )
    }

    if (sizeOpen) {
        ChoiceDialog(
            title = "Page size",
            options = PageSize.entries.map { it.title },
            selected = PageSize.entries.indexOf(note.pageSize),
            onPick = { index ->
                sizeOpen = false
                replaceNote(note.copy(pageSize = PageSize.entries[index]))
            },
            onDismiss = { sizeOpen = false },
        )
    }

    if (textOpen) {
        InputDialog(
            title = "Add text",
            label = "Text",
            onConfirm = { value ->
                textOpen = false
                if (value.isNotBlank()) {
                    commit(page.copy(texts = page.texts + TextBox(x = 0.08f, y = 0.1f, text = value)))
                }
            },
            onDismiss = { textOpen = false },
        )
    }

    if (mathOpen) {
        AlertDialog(
            onDismissRequest = { mathOpen = false },
            title = { Text("Maths") },
            text = {
                Column {
                    OutlinedTextField(
                        value = mathInput,
                        onValueChange = { mathInput = it; mathResult = null },
                        label = { Text("Expression or equation") },
                        singleLine = true,
                        placeholder = { Text("2x + 3 = 11") },
                    )
                    val result = mathResult
                    if (result != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = result.error ?: result.answer,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (result.error == null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        )
                        result.steps.forEach { step ->
                            Text(
                                text = "· $step",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { mathResult = MathSolver.solve(mathInput) }) { Text("Solve") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        val answer = mathResult?.answer
                        mathOpen = false
                        if (!answer.isNullOrBlank() && mathResult?.error == null) {
                            commit(
                                page.copy(
                                    texts = page.texts + TextBox(
                                        x = 0.08f,
                                        y = 0.12f,
                                        text = "$mathInput  →  $answer",
                                        size = 0.032f,
                                    )
                                )
                            )
                        }
                    },
                    enabled = mathResult?.error == null && mathResult != null,
                ) {
                    Text("Insert")
                }
            },
        )
    }
}

// --- page -------------------------------------------------------------------

@Composable
private fun PageCanvas(
    page: Page,
    ratio: Float,
    livePoints: List<InkPoint>,
    liveInk: Int,
    liveHighlighter: Boolean,
    width: Float,
    selection: Set<Int>,
    lassoRect: Rect?,
    onStroke: (InkStroke) -> Unit,
    onLive: (List<InkPoint>) -> Unit,
    onErase: (Pair<Float, Float>) -> Unit,
    onLasso: (Rect?) -> Unit,
    onLassoEnd: (Rect?) -> Unit,
) {
    val background = remember(page.background) { NoteStore.decode(page.background)?.asImageBitmap() }
    val density = LocalDensity.current
    val paper = Color.White
    val rule = Color(0xFFB9C6D6)

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val pageWidth = maxWidth
        val pageHeight = pageWidth / ratio
        Box(
            Modifier
                .fillMaxWidth()
                .height(pageHeight)
                .background(paper, MaterialTheme.shapes.small)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
        ) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(page, liveHighlighter, selection) {
                        // the stroke being drawn is accumulated here, inside the
                        // gesture coroutine: reading a Compose state from here would
                        // see the value from when the block was created
                        val stroke = ArrayList<InkPoint>()
                        var dragStart: Pair<Float, Float>? = null
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull() ?: continue
                                val x = (change.position.x / size.width).coerceIn(0f, 1f)
                                val y = (change.position.y / size.height).coerceIn(0f, 1f)
                                when (event.type) {
                                    PointerEventType.Press -> {
                                        stroke.clear()
                                        stroke.add(InkPoint(x, y, change.pressure))
                                        dragStart = x to y
                                        onLive(stroke.toList())
                                        onLasso(Rect(x, y, x, y))
                                    }

                                    PointerEventType.Move -> {
                                        if (stroke.isEmpty()) continue
                                        stroke.add(InkPoint(x, y, change.pressure))
                                        onLive(stroke.toList())
                                        dragStart?.let { from -> onLasso(Rect(from.first, from.second, x, y)) }
                                    }

                                    PointerEventType.Release -> {
                                        val drawn = stroke.toList()
                                        stroke.clear()
                                        onLive(emptyList())
                                        if (drawn.size <= 1) {
                                            onErase(x to y)
                                        } else {
                                            onStroke(
                                                InkStroke(
                                                    points = drawn,
                                                    color = liveInk,
                                                    width = width,
                                                    highlighter = liveHighlighter,
                                                )
                                            )
                                        }
                                        val from = dragStart
                                        onLassoEnd(from?.let { Rect(it.first, it.second, x, y) })
                                        dragStart = null
                                    }
                                }
                                change.consume()
                            }
                        }
                    }
            ) {
                // the imported PDF page, if this page came from one
                background?.let { image ->
                    drawImage(
                        image = image,
                        dstSize = androidx.compose.ui.unit.IntSize(
                            size.width.toInt(),
                            size.height.toInt(),
                        ),
                    )
                }

                when (page.template) {
                    Template.RULED -> {
                        var y = size.height * 0.06f
                        while (y < size.height) {
                            drawLine(rule, Offset(0f, y), Offset(size.width, y), 1f)
                            y += size.height * 0.045f
                        }
                    }

                    Template.GRID -> {
                        var y = size.height * 0.05f
                        while (y < size.height) {
                            drawLine(rule.copy(alpha = 0.7f), Offset(0f, y), Offset(size.width, y), 1f)
                            y += size.height * 0.045f
                        }
                        var x = size.width * 0.05f
                        while (x < size.width) {
                            drawLine(rule.copy(alpha = 0.7f), Offset(x, 0f), Offset(x, size.height), 1f)
                            x += size.width * 0.045f
                        }
                    }

                    Template.DOTTED -> {
                        var y = size.height * 0.05f
                        while (y < size.height) {
                            var x = size.width * 0.05f
                            while (x < size.width) {
                                drawCircle(rule, radius = 1.6f, center = Offset(x, y))
                                x += size.width * 0.045f
                            }
                            y += size.height * 0.045f
                        }
                    }

                    Template.BLANK -> Unit
                }

                page.strokes.forEachIndexed { index, stroke ->
                    val selected = index in selection
                    drawStroke(stroke, size, if (selected) Color(0xFF4285F4) else null)
                }
                if (livePoints.size > 1) {
                    drawStroke(
                        InkStroke(livePoints, liveInk, width, liveHighlighter),
                        size,
                        null,
                    )
                }
                lassoRect?.let { rect ->
                    val left = rect.left * size.width
                    val top = rect.top * size.height
                    val right = rect.right * size.width
                    val bottom = rect.bottom * size.height
                    drawRect(
                        color = Color(0xFF4285F4).copy(alpha = 0.15f),
                        topLeft = Offset(minOf(left, right), minOf(top, bottom)),
                        size = Size(abs(right - left), abs(bottom - top)),
                    )
                }
            }

            // typed content sits above the ink so it is always readable
            page.texts.forEach { box ->
                Text(
                    text = box.text,
                    color = Color(box.color),
                    fontSize = with(density) { (pageWidth.value * box.size).sp },
                    modifier = Modifier.offset(
                        x = pageWidth * box.x,
                        y = pageHeight * box.y,
                    ),
                )
            }
        }
    }
}

/** One stroke, with the taper that comes from the pen's real pressure. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStroke(
    stroke: InkStroke,
    canvas: Size,
    selectedColor: Color?,
) {
    val color = selectedColor ?: Color(stroke.color)
    val base = max(stroke.width * canvas.width, 1.4f)
    val alpha = if (stroke.highlighter) 0.35f else 1f
    if (stroke.points.size == 1) {
        val p = stroke.points.first()
        drawCircle(
            color = color.copy(alpha = alpha),
            radius = base * 0.5f,
            center = Offset(p.x * canvas.width, p.y * canvas.height),
        )
        return
    }
    for (i in 1 until stroke.points.size) {
        val a = stroke.points[i - 1]
        val b = stroke.points[i]
        val pressure = ((a.p + b.p) / 2f).coerceIn(0f, 1f)
        val w = base * (if (stroke.highlighter) 3.2f else (0.55f + 0.9f * pressure))
        drawLine(
            color = color.copy(alpha = alpha),
            start = Offset(a.x * canvas.width, a.y * canvas.height),
            end = Offset(b.x * canvas.width, b.y * canvas.height),
            strokeWidth = w,
            cap = if (stroke.highlighter) StrokeCap.Square else StrokeCap.Round,
        )
    }
}

private fun InkStroke.near(point: Pair<Float, Float>, radius: Float): Boolean =
    points.any { p -> abs(p.x - point.first) < radius && abs(p.y - point.second) < radius }

private data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val minX get() = minOf(left, right)
    val maxX get() = maxOf(left, right)
    val minY get() = minOf(top, bottom)
    val maxY get() = maxOf(top, bottom)

    fun overlaps(other: Rect): Boolean =
        minX <= other.maxX && maxX >= other.minX && minY <= other.maxY && maxY >= other.minY
}

private fun InkStroke.bounds(): Rect = Rect(
    points.minOfOrNull { it.x } ?: 0f,
    points.minOfOrNull { it.y } ?: 0f,
    points.maxOfOrNull { it.x } ?: 0f,
    points.maxOfOrNull { it.y } ?: 0f,
)

// --- small pieces -----------------------------------------------------------

@Composable
private fun ToolButton(icon: Int, label: String, selected: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            tint = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun WidthButton(width: Float, onWidth: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        listOf(0.0025f, 0.0045f, 0.0075f).forEach { size ->
            IconButton(onClick = { onWidth(size) }) {
                Canvas(Modifier.size(22.dp)) {
                    drawCircle(
                        color = if (width == size) Color(0xFF4285F4) else Color(0xFF5F6368),
                        radius = this.size.minDimension * (0.18f + size * 40f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChoiceDialog(
    title: String,
    options: List<String>,
    selected: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { index, option ->
                    Surface(
                        onClick = { onPick(index) },
                        shape = MaterialTheme.shapes.medium,
                        color = if (index == selected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    ) {
                        Text(
                            text = option,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun InputDialog(
    title: String,
    label: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                modifier = Modifier.heightIn(min = 56.dp),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(value) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Kept so the file always has a tab target and the lasso has a visible outline. */
@Composable
private fun EmptyHint(text: String) {
    Text(
        text = text,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
