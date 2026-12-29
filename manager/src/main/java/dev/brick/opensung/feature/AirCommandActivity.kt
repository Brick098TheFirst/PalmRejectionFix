package dev.brick.opensung.feature

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.brick.opensung.MainActivity
import dev.brick.opensung.R
import dev.brick.opensung.capture.CaptureWorkspace
import dev.brick.opensung.core.ModuleConfig
import dev.brick.opensung.core.PenButton
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Slot
import dev.brick.opensung.core.Store
import dev.brick.opensung.overlay.HoverService
import dev.brick.opensung.ui.IconBadge
import dev.brick.opensung.ui.OpensungTheme

/**
 * Air Command: the S Pen command hub. One large, pen-friendly surface that gathers the
 * tools people reach for while writing: capture, note, magnifier, screenshot and
 * the floating pen menu. It can be opened from the pen button, a menu shortcut or the
 * manager's Features tab.
 */
class AirCommandActivity : ComponentActivity() {

    private var busy by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs = remember { Store.load(this) }
            OpensungTheme(
                mode = prefs.themeMode,
                palette = prefs.menuLook.takeIf { prefs.appColorTheme },
            ) {
                AirCommandScreen(
                    notesInstalled = dev.brick.opensung.core.OpensungNotes.isInstalled(this),
                    busy = busy,
                    onRun = ::runAndClose,
                    onClose = { finish() },
                )
            }
        }
    }

    private fun runAndClose(slot: Slot) {
        if (slot.type == "dex") {
            if (busy) return
            busy = true
            Thread {
                val message = PenButton.performSlot(applicationContext, slot)
                Handler(Looper.getMainLooper()).post {
                    busy = false
                    if (message != null) Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
                    finish()
                }
            }.start()
            return
        }
        finish()
        // Let this activity leave the screen before a capture tool takes its frame.
        Handler(Looper.getMainLooper()).postDelayed({
            when (slot.type) {
                "manager" -> startActivity(
                    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                "menu" -> HoverService.toggleMenuFrom(this)
                "select", "write", "note", "notes" -> CaptureWorkspace.launch(this, slot)
                "palm" -> {
                    val message = PenButton.performSlot(this, slot)
                    if (message != null) Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                }
                else -> {
                    val message = PenButton.performSlot(this, slot)
                    if (message != null) Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                }
            }
        }, 140)
    }

}

private data class Command(
    val title: String,
    val detail: String,
    val icon: Int,
    val slot: Slot,
)

@Composable
private fun AirCommandScreen(
    notesInstalled: Boolean,
    busy: Boolean,
    onRun: (Slot) -> Unit,
    onClose: () -> Unit,
) {
    val commands = listOf(
        Command("Smart Select", "Crop, copy, save or pin an area", R.drawable.ic_screenshot, Slot("select", label = "Smart select")),
        Command("Screen Write", "Annotate a screenshot with the pen", R.drawable.ic_touch, Slot("write", label = "Screen write")),
        Command("Quick Note", "A fresh note, right now", R.drawable.ic_pen, Slot("note", label = "Quick note")),
        Command("Screenshot", "System screenshot with thumbnail", R.drawable.ic_screenshot, Slot("screenshot", label = "Screenshot")),
        Command("Magnifier", "Zoom into the screen with the pen", R.drawable.ic_magnifier, Slot("magnifier", label = "Magnifier")),
        Command("Opensung DeX", "Desktop mode with taskbar and windows", R.drawable.ic_dex, Slot("dex", label = "Opensung DeX")),
        Command("Pen menu", "Open the floating pen button menu", R.drawable.ic_apps, Slot("menu", label = "Pen menu")),
        Command(
            "Opensung Notes",
            if (notesInstalled) "Open a blank note in Notes" else "Opensung Notes is not installed",
            R.drawable.ic_pen,
            Slot("notes", label = "Opensung note"),
        ),
        Command("Opensung Manager", "Drivers, gestures and all settings", R.drawable.ic_settings, Slot("manager", label = "Opensung Manager")),
        Command("Palm rejection", "Flip finger blocking on or off", R.drawable.ic_palm, Slot("palm", label = "Palm rejection")),
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                IconBadge(
                    icon = painterResource(R.drawable.ic_aircommand),
                    size = 52,
                    container = MaterialTheme.colorScheme.primaryContainer,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Air Command",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "S Pen command centre",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onClose) { Text("Close") }
            }

            Surface(
                shape = RoundedCornerShape(30.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    MaterialTheme.colorScheme.tertiaryContainer,
                                )
                            )
                        )
                        .padding(horizontal = 22.dp, vertical = 18.dp),
                ) {
                    Column {
                        Text(
                            "Everything the S Pen can do, one tap away",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Built for the pen: large targets, generous spacing, no tiny toolbars.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                        )
                    }
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 170.dp),
                contentPadding = PaddingValues(20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(commands) { command ->
                    Surface(
                        onClick = { onRun(command.slot) },
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.height(146.dp),
                    ) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            IconBadge(
                                icon = painterResource(command.icon),
                                size = 46,
                                container = MaterialTheme.colorScheme.primaryContainer,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Column {
                                Text(
                                    command.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                                Text(
                                    command.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (busy) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false,
            ),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.38f))
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 4.dp,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 22.dp),
                    ) {
                        CircularProgressIndicator(strokeWidth = 4.dp, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.width(16.dp))
                        Text("Starting Opensung DeX…", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}
