package dev.brick.opensung.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.brick.opensung.core.ThemeMode
import dev.brick.opensung.ui.ChoiceChip
import dev.brick.opensung.ui.OpensungTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** The pen workspace shared by Smart Select, Screen Write and Quick Note. */
class CaptureActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val mode = intent.getStringExtra(EXTRA_MODE) ?: CaptureWorkspace.WRITE
        val sourcePath = intent.getStringExtra(EXTRA_SOURCE)
        if (sourcePath == null) {
            finish()
            return
        }
        setContent {
            OpensungTheme(mode = ThemeMode.SYSTEM) {
                CaptureScreen(
                    mode = mode,
                    sourcePath = sourcePath,
                    onClose = { finish() },
                )
            }
        }
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_SOURCE = "source"
    }
}

private val palette = listOf(
    Color.White,
    Color.Black,
    Color(0xFF2F80ED.toInt()),
    Color(0xFFEB5757.toInt()),
    Color(0xFFF2C94C.toInt()),
    Color(0xFF27AE60.toInt()),
    Color(0xFF9B51E0.toInt()),
)

private const val CELL_LINE_EVERY = 6

/** Colour and width of the blue ink Math Solver writes for the answer. */
private val mathBlue = Color(0xFF2684FF.toInt())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CaptureScreen(mode: String, sourcePath: String, onClose: () -> Unit) {
    val selectionMode = mode == CaptureWorkspace.SELECT
    val title = when (mode) {
        CaptureWorkspace.SELECT -> "Smart select"
        CaptureWorkspace.NOTE -> "Quick note"
        CaptureWorkspace.MATH -> "Math solver"
        else -> "Screen write"
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var decodeFailed by remember { mutableStateOf(false) }
    val frame by produceState<Bitmap?>(initialValue = null, sourcePath) {
        value = withContext(Dispatchers.IO) {
            try {
                BitmapFactory.decodeFile(sourcePath)
            } catch (t: Throwable) {
                null
            }
        }
        if (value == null) decodeFailed = true
    }
    var view by remember { mutableStateOf<CaptureCanvasView?>(null) }
    var canUndo by remember { mutableStateOf(false) }
    var canRedo by remember { mutableStateOf(false) }
    var canOutput by remember { mutableStateOf(!selectionMode) }
    var tool by remember { mutableStateOf(PenTool.PEN) }
    var shape by remember { mutableStateOf(SelectionShape.RECTANGLE) }
    var colour by remember { mutableStateOf(Color.White) }
    var widthDp by remember { mutableStateOf(4f) }
    var picker by remember { mutableStateOf(false) }
    var pickedHex by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // Math Solver: off until turned on with the "Math solver" chip, exactly like the
    // Samsung Notes toggle. The preference lives in the activity's saved state so screen
    // rotation keeps it, and it is on by default for Quick Note pages.
    var mathSolver by remember {
        mutableStateOf(mode == CaptureWorkspace.NOTE || mode == CaptureWorkspace.MATH)
    }
    var mathStatus by remember { mutableStateOf<String?>(null) }
    var mathBusy by remember { mutableStateOf(false) }
    var showTypeDialog by remember { mutableStateOf(false) }
    var typedEquation by remember { mutableStateOf("") }
    val notify = { message: String ->
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
    val refreshFlags: (CaptureCanvasView) -> Unit = { v ->
        canUndo = v.canUndo
        canRedo = v.canRedo
        canOutput = v.canSaveSelection
    }

    // Clear stale Math Solver messages when the editor opens or the source changes.
    LaunchedEffect(sourcePath) {
        MathSolverState.pendingMessage = null
        MathSolverState.pendingGenerated = null
        MathSolverState.solvedRects.clear()
    }
    // Poll the hand-off queues used by the background recogniser. A short interval is
    // fine because the recogniser only posts here after a solve or a listener call.
    LaunchedEffect(Unit) {
        while (true) {
            MathSolverState.pendingMessage?.let { message ->
                MathSolverState.pendingMessage = null
                mathStatus = message
            }
            delay(120)
        }
    }

    fun runOutput(kind: String, done: (Boolean, String) -> Unit) {
        val canvas = view ?: return
        if (busy) return
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                val image = canvas.renderImage(cropSelection = selectionMode)
                    ?: return@withContext (false to "Nothing to save")
                try {
                    val output = when (kind) {
                        "save" -> CaptureWorkspace.save(canvas.context, image)
                        "copy" -> CaptureWorkspace.copy(canvas.context, image)
                        "share" -> CaptureWorkspace.share(canvas.context, image)
                        "pin" -> CaptureWorkspace.pin(canvas.context, image)
                        else -> false
                    }
                    output to when (kind) {
                        "save" -> if (output) "Saved to Pictures/Opensung" else "Could not save"
                        "copy" -> if (output) "Copied to clipboard" else "Could not copy"
                        "share" -> if (output) "Opening share sheet" else "Could not share"
                        "pin" -> if (output) "Pinned to the screen" else "Could not pin"
                        else -> "Done"
                    }
                } finally {
                    image.recycle()
                }
            }
            busy = false
            done(result.first, result.second)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            view?.release()
            MathSolverState.pendingGenerated = null
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = when {
                                selectionMode -> "Draw an area with the S Pen"
                                mathSolver -> "Math solver on — end an equation with = in blue ink"
                                else -> "Use the S Pen to write on the page"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    TextButton(onClick = onClose) { Text("Close") }
                },
                actions = {
                    if (!selectionMode) {
                        TextButton(
                            enabled = canUndo,
                            onClick = { view?.undo(); view?.let { refreshFlags(it) } },
                        ) { Text("Undo") }
                        TextButton(
                            enabled = canRedo,
                            onClick = { view?.redo(); view?.let { refreshFlags(it) } },
                        ) { Text("Redo") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        bottomBar = {
            CaptureControls(
                selectionMode = selectionMode,
                shape = shape,
                onShape = {
                    shape = it
                    view?.setSelectionShape(it)
                    view?.let { v -> refreshFlags(v) }
                },
                tool = tool,
                onTool = {
                    tool = it
                    picker = false
                    view?.setColourPicker(false)
                    view?.brushTool = it
                },
                colour = colour,
                onColour = {
                    colour = it
                    view?.brushColor = it.toArgb()
                    if (tool == PenTool.ERASER) {
                        tool = PenTool.PEN
                        view?.brushTool = PenTool.PEN
                    }
                },
                widthDp = widthDp,
                onWidth = {
                    widthDp = it
                    view?.brushWidthDp = it
                },
                picker = picker,
                onPicker = {
                    picker = !picker
                    view?.setColourPicker(picker)
                    if (!picker) pickedHex = null
                },
                pickedHex = pickedHex,
                busy = busy,
                canOutput = canOutput,
                onClear = { view?.clear(); view?.let { refreshFlags(it) } },
                onAction = { kind, done -> runOutput(kind, done) },
                onClose = onClose,
                mathSolver = mathSolver,
                onMathToggle = { on ->
                    mathSolver = on
                    view?.mathSolver = on
                    if (on) {
                        val ready = runCatching { MathScanner.isInkModelReady() }.getOrDefault(false)
                        mathStatus = if (ready) {
                            "Write an equation like 12 + 7 = and lift the pen"
                        } else {
                            "Write an equation like 12 + 7 = — downloading handwriting model for better accuracy…"
                        }
                        if (!ready) {
                            scope.launch {
                                val downloaded = withContext(Dispatchers.IO) {
                                    runCatching { MathScanner.ensureInkModel() }.getOrDefault(false)
                                }
                                mathStatus = if (downloaded) {
                                    "Handwriting model ready — end an equation with = and lift the pen"
                                } else {
                                    "Offline handwriting model unavailable; OCR + typing still work"
                                }
                            }
                        }
                    } else {
                        mathStatus = null
                    }
                },
                onSolveNow = {
                    val canvas = view ?: return@CaptureControls
                    if (mathSolver) canvas.manualSolve()
                },
                onTypeEquation = { if (mathSolver) showTypeDialog = true },
                mathStatus = mathStatus,
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            AndroidView(
                factory = { ctx ->
                    CaptureCanvasView(ctx).also { created ->
                        created.selectionMode = selectionMode
                        created.brushColor = colour.toArgb()
                        created.brushWidthDp = widthDp
                        created.mathSolver = mathSolver
                        created.onChanged = {
                            canUndo = created.canUndo
                            canRedo = created.canRedo
                            canOutput = created.canSaveSelection
                        }
                        created.onPicked = { hex, colourInt ->
                            pickedHex = hex
                            colour = Color(colourInt)
                            created.brushColor = colourInt
                            created.setColourPicker(false)
                            picker = false
                        }
                        // Math Solver recognition: Digital Ink first (real strokes),
                        // then OCR of the equation region if no ink model is present.
                        created.onMathRecognise = { strokes, done ->
                            scope.launch {
                                mathBusy = true
                                val results = withContext(Dispatchers.Default) {
                                    val ink = MathScanner.recogniseInk(strokes)
                                    val inkUsable = ink.any { MathSolver.clean(it).contains('=') }
                                    if (inkUsable) ink else {
                                        val region = created.renderRegion(strokes)
                                        val ocr = if (region != null) {
                                            val text = MathScanner.recogniseBitmap(region)
                                            region.recycle()
                                            text
                                        } else emptyList()
                                        if (ocr.isNotEmpty() || ink.isEmpty()) ocr else ink
                                    }
                                }
                                mathBusy = false
                                if (results.isEmpty()) {
                                    MathSolverState.pendingMessage =
                                        "Could not read the writing — use Type, or write a little larger"
                                }
                                done(results)
                            }
                        }
                        created.onMathResult = { answer, ok ->
                            scope.launch {
                                mathStatus = if (ok) "Answer written in blue: $answer" else null
                                if (ok) {
                                    // Written on the main thread by the canvas after the
                                    // background recogniser returns.
                                    refreshFlags(created)
                                }
                            }
                        }
                        view = created
                    }
                },
                update = { canvas ->
                    val image = frame
                    if (image != null && canvas.imageWidth == 0) {
                        canvas.setImage(image)
                        canvas.mathSolver = mathSolver
                        refreshFlags(canvas)
                    }
                    canvas.mathSolver = mathSolver
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (frame == null) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        if (decodeFailed) "Could not open this image" else "Preparing the page…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (busy || mathBusy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                )
            }
        }
    }

    if (showTypeDialog) {
        TypeEquationDialog(
            value = typedEquation,
            onValue = { typedEquation = it },
            onDismiss = { showTypeDialog = false },
            onSolve = {
                showTypeDialog = false
                val canvas = view ?: return@TypeEquationDialog
                val typed = typedEquation.trim().let { if (it.endsWith("=")) it else "$it =" }
                when (val outcome = MathSolver.solve(typed)) {
                    is MathSolver.Outcome.Solved -> {
                        val ok = canvas.writeTypedAnswer(outcome.result.answerText, typedEquation)
                        mathStatus = if (ok) "Answer written in blue: ${outcome.result.answer}" else null
                        if (!ok) notify("No room on the page for the answer")
                    }
                    is MathSolver.Outcome.Failed -> {
                        mathStatus = outcome.reason
                        notify(outcome.reason)
                    }
                }
            },
        )
    }
}

@Composable
private fun TypeEquationDialog(
    value: String,
    onValue: (String) -> Unit,
    onDismiss: () -> Unit,
    onSolve: () -> Unit,
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Type an equation") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = value,
                    onValueChange = onValue,
                    singleLine = true,
                    label = { Text("Equation") },
                    placeholder = { Text("e.g. 12 + 7 = or 2x + 5 = 15") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                )
                Text(
                    "The answer is written on the page in blue ink you can move or erase.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onSolve, enabled = value.isNotBlank()) { Text("Solve") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun CaptureControls(
    selectionMode: Boolean,
    shape: SelectionShape,
    onShape: (SelectionShape) -> Unit,
    tool: PenTool,
    onTool: (PenTool) -> Unit,
    colour: Color,
    onColour: (Color) -> Unit,
    widthDp: Float,
    onWidth: (Float) -> Unit,
    picker: Boolean,
    onPicker: () -> Unit,
    pickedHex: String?,
    busy: Boolean,
    canOutput: Boolean,
    onClear: () -> Unit,
    onAction: (String, (Boolean, String) -> Unit) -> Unit,
    onClose: () -> Unit,
    mathSolver: Boolean,
    onMathToggle: (Boolean) -> Unit,
    onSolveNow: () -> Unit,
    onTypeEquation: () -> Unit,
    mathStatus: String?,
) {
    val context = LocalContext.current
    val notify = { message: String ->
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            if (selectionMode) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Shape",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SelectionShape.entries.forEach { option ->
                        ChoiceChip(
                            text = when (option) {
                                SelectionShape.RECTANGLE -> "Rectangle"
                                SelectionShape.OVAL -> "Oval"
                                SelectionShape.LASSO -> "Lasso"
                            },
                            selected = shape == option,
                            onClick = { onShape(option) },
                        )
                    }
                }
                Text(
                    text = "Then Copy, Share, Pin — or Save to Pictures/Opensung.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 4.dp),
                )
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    ChoiceChip(
                        text = "Pen",
                        selected = tool == PenTool.PEN && !picker,
                        onClick = {
                            onPickerOffIfNeeded(picker, onPicker)
                            onTool(PenTool.PEN)
                        },
                    )
                    ChoiceChip(
                        text = "Highlighter",
                        selected = tool == PenTool.HIGHLIGHTER && !picker,
                        onClick = {
                            onPickerOffIfNeeded(picker, onPicker)
                            onTool(PenTool.HIGHLIGHTER)
                        },
                    )
                    ChoiceChip(
                        text = "Eraser",
                        selected = tool == PenTool.ERASER && !picker,
                        onClick = {
                            onPickerOffIfNeeded(picker, onPicker)
                            onTool(PenTool.ERASER)
                        },
                    )
                    ChoiceChip("Eyedropper", picker, onClick = onPicker)
                    pickedHex?.let {
                        Spacer(Modifier.width(4.dp))
                        StatusSwatch(it, colour)
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                ) {
                    palette.forEach { swatch ->
                        val selected = colour == swatch && tool != PenTool.ERASER
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .clickable { onColour(swatch) },
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .background(swatch, CircleShape)
                                    .border(
                                        width = if (selected) 3.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant,
                                        shape = CircleShape,
                                    )
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${widthDp.roundToInt()} dp",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = widthDp,
                        onValueChange = onWidth,
                        valueRange = 1.5f..16f,
                        modifier = Modifier.width(120.dp),
                    )
                }
                // Math Solver row. Turn it on, write an equation ending in `=`, and the
                // answer appears below in blue ink that behaves like handwriting.
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp)
                        .horizontalScroll(rememberScrollState()),
                ) {
                    ChoiceChip(
                        text = "Math solver",
                        selected = mathSolver,
                        onClick = { onMathToggle(!mathSolver) },
                    )
                    if (mathSolver) {
                        Spacer(
                            Modifier
                                .size(14.dp)
                                .background(mathBlue, CircleShape),
                        )
                        Text(
                            "Blue = answer",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = onSolveNow,
                            enabled = !busy,
                        ) { Text("Solve now") }
                        TextButton(
                            onClick = onTypeEquation,
                            enabled = !busy,
                        ) { Text("Type") }
                    }
                }
                mathStatus?.takeIf { it.isNotBlank() }?.let { status ->
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selectionMode) {
                    FilledTonalButton(
                        onClick = {
                            onAction("copy") { ok, msg ->
                                notify(msg)
                                if (ok) onClose()
                            }
                        },
                        enabled = !busy && canOutput,
                        modifier = Modifier.weight(1f),
                    ) { Text("Copy") }
                    FilledTonalButton(
                        onClick = { onAction("share") { _, msg -> notify(msg) } },
                        enabled = !busy && canOutput,
                        modifier = Modifier.weight(1f),
                    ) { Text("Share") }
                    FilledTonalButton(
                        onClick = {
                            onAction("pin") { ok, msg ->
                                notify(msg)
                                if (ok) onClose()
                            }
                        },
                        enabled = !busy && canOutput,
                        modifier = Modifier.weight(1f),
                    ) { Text("Pin") }
                } else {
                    OutlinedButton(
                        onClick = onClear,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) { Text("Clear") }
                }
                Button(
                    enabled = !busy && canOutput,
                    onClick = {
                        onAction("save") { _, msg ->
                            notify(msg)
                            onClose()
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Save") }
            }
        }
    }
}

private fun onPickerOffIfNeeded(picker: Boolean, onPicker: () -> Unit) {
    if (picker) onPicker()
}

@Composable
private fun StatusSwatch(hex: String, colour: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 4.dp),
    ) {
        Box(
            Modifier
                .size(20.dp)
                .background(colour, CircleShape)
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = hex,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
