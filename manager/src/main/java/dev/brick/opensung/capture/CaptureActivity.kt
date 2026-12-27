package dev.brick.opensung.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.brick.opensung.core.ThemeMode
import dev.brick.opensung.ui.ChoiceChip
import dev.brick.opensung.ui.Note
import dev.brick.opensung.ui.OpensungTheme
import kotlinx.coroutines.Dispatchers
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CaptureScreen(mode: String, sourcePath: String, onClose: () -> Unit) {
    val selectionMode = mode == CaptureWorkspace.SELECT
    val title = when (mode) {
        CaptureWorkspace.SELECT -> "Smart select"
        CaptureWorkspace.NOTE -> "Quick note"
        else -> "Screen write"
    }
    val scope = rememberCoroutineScope()
    val frame by produceState<Bitmap?>(initialValue = null, sourcePath) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(sourcePath) }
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

    fun refreshFlags(v: CaptureCanvasView) {
        canUndo = v.canUndo
        canRedo = v.canRedo
        canOutput = v.canSaveSelection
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
        onDispose { view?.release() }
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
                            text = if (selectionMode) "Draw an area with the S Pen"
                            else "Use the S Pen to write on the page",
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
                        view = created
                    }
                },
                update = { canvas ->
                    val image = frame
                    if (image != null && canvas.imageWidth == 0) {
                        canvas.setImage(image)
                        refreshFlags(canvas)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (frame == null) {
                Text(
                    "Preparing the page…",
                    modifier = Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (busy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                )
            }
        }
    }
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
                        "Size",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = widthDp,
                        onValueChange = onWidth,
                        valueRange = 1.5f..16f,
                        modifier = Modifier.width(150.dp),
                    )
                    Text(
                        "${widthDp.roundToInt()} dp",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
