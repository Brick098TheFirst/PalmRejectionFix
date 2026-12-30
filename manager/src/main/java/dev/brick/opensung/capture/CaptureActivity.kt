package dev.brick.opensung.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.brick.opensung.core.ThemeMode
import dev.brick.opensung.ui.OpensungTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The pen workspace shared by Smart Select, Screen Write and Quick Note.
 *
 * Screen Write and Quick Note draw directly over the full-screen image: the canvas is
 * edge to edge with no card, frame or inset around it, the system bars are hidden,
 * and only a few small floating controls sit above the page (tools on the left, save
 * on the right). Everything else - palette, size, undo, share, opensung-notes hand-off -
 * lives in a compact panel that opens on demand, so the writing surface stays clear.
 */
class CaptureActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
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
    Color(0xFF111111.toInt()),
    Color(0xFF2F80ED.toInt()),
    Color(0xFFEB5757.toInt()),
    Color(0xFFF2C94C.toInt()),
    Color(0xFF27AE60.toInt()),
    Color(0xFF9B51E0.toInt()),
)

@Composable
private fun CaptureScreen(mode: String, sourcePath: String, onClose: () -> Unit) {
    val selectionMode = mode == CaptureWorkspace.SELECT
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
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
    var toolsOpen by remember { mutableStateOf(selectionMode) }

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
                    val folder = if (mode == CaptureWorkspace.WRITE) "Screenshots" else "Opensung"
                    val output = when (kind) {
                        "save" -> CaptureWorkspace.save(canvas.context, image, folder)
                        "copy" -> CaptureWorkspace.copy(canvas.context, image)
                        "share" -> CaptureWorkspace.share(canvas.context, image)
                        "pin" -> CaptureWorkspace.pin(canvas.context, image)
                        "notes" -> CaptureWorkspace.saveToNotes(
                            canvas.context,
                            image,
                            when (mode) {
                                CaptureWorkspace.WRITE -> "Screen write"
                                CaptureWorkspace.NOTE -> "Quick note"
                                CaptureWorkspace.SELECT -> "Smart select"
                                else -> "Opensung note"
                            },
                        )
                        else -> false
                    }
                    output to when (kind) {
                        "save" -> if (output) "Saved to Pictures/$folder" else "Could not save"
                        "copy" -> if (output) "Copied to clipboard" else "Could not copy"
                        "share" -> if (output) "Opening share sheet" else "Could not share"
                        "pin" -> if (output) "Pinned to the screen" else "Could not pin"
                        "notes" -> if (output) "Saved to Opensung Notes" else "Update Opensung Notes to save this note"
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

    fun notify(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    DisposableEffect(Unit) {
        onDispose { view?.release() }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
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
                color = Color.White.copy(alpha = 0.8f),
            )
        }

        if (busy) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .align(Alignment.TopCenter),
            )
        }

        // Small close button: no bar, no card around the page.
        RoundButton(
            text = "✕",
            contentDescription = "Close",
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(14.dp),
            onClick = onClose,
        )

        // Tools toggle, bottom left.
        RoundButton(
            text = if (toolsOpen) "▾" else "✎",
            contentDescription = "Tools",
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(14.dp),
            onClick = { toolsOpen = !toolsOpen },
        )

        // Small primary save button, bottom right. Saves the annotated capture and finishes.
        PillButton(
            text = "Save",
            enabled = !busy && canOutput,
            primary = true,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(14.dp),
            onClick = {
                runOutput("save") { ok, msg ->
                    notify(msg)
                    if (ok) onClose()
                }
            },
        )

        if (toolsOpen) {
            CaptureToolsPanel(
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
                canUndo = canUndo,
                canRedo = canRedo,
                busy = busy,
                canOutput = canOutput,
                onUndo = { view?.undo(); view?.let { refreshFlags(it) } },
                onRedo = { view?.redo(); view?.let { refreshFlags(it) } },
                onClear = { view?.clear(); view?.let { refreshFlags(it) } },
                onAction = { kind, done -> runOutput(kind, done) },
                notify = ::notify,
            )
        }
    }
}

@Composable
private fun CaptureToolsPanel(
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
    canUndo: Boolean,
    canRedo: Boolean,
    busy: Boolean,
    canOutput: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClear: () -> Unit,
    onAction: (String, (Boolean, String) -> Unit) -> Unit,
    notify: (String) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = 76.dp, start = 14.dp, end = 14.dp),
        contentAlignment = Alignment.BottomStart,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 430.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xE6222228))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (selectionMode) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SelectionShape.entries.forEach { option ->
                        MiniChip(
                            text = when (option) {
                                SelectionShape.RECTANGLE -> "Rect"
                                SelectionShape.OVAL -> "Oval"
                                SelectionShape.LASSO -> "Lasso"
                            },
                            selected = shape == option,
                            onClick = { onShape(option) },
                        )
                    }
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MiniChip("Pen", tool == PenTool.PEN && !picker) {
                        if (picker) onPicker()
                        onTool(PenTool.PEN)
                    }
                    MiniChip("Highlighter", tool == PenTool.HIGHLIGHTER && !picker) {
                        if (picker) onPicker()
                        onTool(PenTool.HIGHLIGHTER)
                    }
                    MiniChip("Eraser", tool == PenTool.ERASER && !picker) {
                        if (picker) onPicker()
                        onTool(PenTool.ERASER)
                    }
                    MiniChip("Pick", picker) { onPicker() }
                    pickedHex?.let {
                        Swatch(it, colour)
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    palette.forEach { swatch ->
                        val selected = colour == swatch && tool != PenTool.ERASER
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable { onColour(swatch) },
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .background(swatch, CircleShape)
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) Color(0xFF80C8FF)
                                        else Color.White.copy(alpha = 0.35f),
                                        shape = CircleShape,
                                    )
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    Slider(
                        value = widthDp,
                        onValueChange = onWidth,
                        valueRange = 1.5f..16f,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${widthDp.roundToInt()}dp",
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.75f),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selectionMode) {
                    MiniChip("Copy", false, enabled = !busy && canOutput) {
                        onAction("copy") { ok, msg ->
                            notify(msg)
                            if (ok) { /* stay or close - user can keep selecting */ }
                        }
                    }
                    MiniChip("Share", false, enabled = !busy && canOutput) {
                        onAction("share") { _, msg -> notify(msg) }
                    }
                    MiniChip("Pin", false, enabled = !busy && canOutput) {
                        onAction("pin") { ok, msg -> notify(msg) }
                    }
                    MiniChip("Notes", false, enabled = !busy && canOutput) {
                        onAction("notes") { _, msg -> notify(msg) }
                    }
                } else {
                    MiniChip("Undo", false, enabled = canUndo) { onUndo() }
                    MiniChip("Redo", false, enabled = canRedo) { onRedo() }
                    MiniChip("Clear", false, enabled = !busy) { onClear() }
                    MiniChip("Share", false, enabled = !busy && canOutput) {
                        onAction("share") { _, msg -> notify(msg) }
                    }
                    MiniChip("Notes", false, enabled = !busy && canOutput) {
                        onAction("notes") { _, msg -> notify(msg) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundButton(
    text: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color(0x99000000))
            .clickable { onClick() },
    ) {
        Text(text, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PillButton(
    text: String,
    enabled: Boolean,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = if (primary) MaterialTheme.colorScheme.primary else Color(0x99000000)
    val fg = if (primary) MaterialTheme.colorScheme.onPrimary else Color.White
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(24.dp))
            .background(bg)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MiniChip(
    text: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(50))
            .background(
                if (selected) Color(0xFF4C8DF6) else Color.White.copy(alpha = 0.12f)
            )
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Swatch(hex: String, colour: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(16.dp)
                .background(colour, CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
        )
        Spacer(Modifier.width(4.dp))
        Text(hex, color = Color.White.copy(alpha = 0.8f), fontSize = 10.sp)
    }
}
