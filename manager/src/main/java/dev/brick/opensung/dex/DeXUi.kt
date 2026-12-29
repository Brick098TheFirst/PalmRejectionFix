package dev.brick.opensung.dex

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.drawable.toBitmap
import dev.brick.opensung.R
import dev.brick.opensung.core.AppEntry
import dev.brick.opensung.core.DeXWallpaper
import kotlin.math.min

/** Full-screen wallpaper for the DeX desktop, built from a Material-style gradient and shapes. */
@Composable
fun DeXWallpaperBackground(wallpaper: DeXWallpaper, modifier: Modifier = Modifier) {
    val colors = wallpaper.colors.map { Color(it) }
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.linearGradient(
                    colors = colors,
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height),
                )
            )
            // Large soft bloom circles, positioned like a desktop wallpaper rather than a flat fill.
            drawCircle(
                color = colors[2].copy(alpha = 0.42f),
                radius = min(size.width, size.height) * 0.52f,
                center = Offset(size.width * 0.78f, size.height * 0.18f),
            )
            drawCircle(
                color = colors[3].copy(alpha = 0.28f),
                radius = min(size.width, size.height) * 0.40f,
                center = Offset(size.width * 0.18f, size.height * 0.86f),
            )
            drawCircle(
                color = colors[1].copy(alpha = 0.35f),
                radius = min(size.width, size.height) * 0.62f,
                center = Offset(size.width * 0.10f, size.height * 0.10f),
            )
            // Subtle diagonal sheen.
            drawRect(
                brush = Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.08f), Color.Transparent, Color.Black.copy(alpha = 0.18f)),
                    start = Offset(size.width * 0.2f, 0f),
                    end = Offset(size.width * 0.8f, size.height),
                )
            )
        }
    }
}

private fun DrawScope.bloom(x: Float, y: Float, r: Float, color: Color) {
    drawCircle(color = color, radius = r, center = Offset(x, y))
}

/** App icon from a [Drawable] rendered once to a bitmap for Compose. */
@Composable
fun DeXAppIcon(entry: AppEntry?, size: Dp, modifier: Modifier = Modifier) {
    val bitmap = remember(entry?.pkg) {
        runCatching { entry?.icon?.toBitmap(96, 96)?.asImageBitmap() }.getOrNull()
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape((size.value * 0.24f).dp))
            .then(
                if (bitmap == null) {
                    Modifier.background(MaterialTheme.colorScheme.secondaryContainer)
                } else Modifier
            ),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = entry?.label,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = entry?.label?.firstOrNull()?.uppercase() ?: "?",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

/**
 * Mouse right-click (secondary button) helper. Runs beside clickable/long-click, so a
 * context menu can be opened with a mouse, the S Pen side button or a long press.
 */
fun Modifier.onSecondaryClick(onClick: () -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                onClick()
            }
        }
    }
}

/** Human-readable size label for window hints. */
fun windowHint(wallpaper: DeXWallpaper): String = when (wallpaper) {
    DeXWallpaper.DAYLIGHT -> "light"
    else -> "dark"
}

@Composable
fun DeXAppMenu(
    app: AppEntry,
    pinned: Boolean,
    onDesktop: Boolean,
    onOpenWindow: () -> Unit,
    onOpenFullscreen: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleDesktop: () -> Unit,
    onAppInfo: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 6.dp,
            modifier = Modifier.width(340.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DeXAppIcon(entry = app, size = 52.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            app.label,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            app.pkg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                DeXMenuAction(R.drawable.ic_dex, "Open in a window", "Freeform, drag the title bar to move", onOpenWindow)
                DeXMenuAction(R.drawable.ic_apps, "Open fullscreen", "Fill the whole display", onOpenFullscreen)
                DeXMenuAction(
                    R.drawable.ic_pin,
                    if (pinned) "Unpin from taskbar" else "Pin to taskbar",
                    "Keep the icon on the DeX taskbar",
                    onTogglePin,
                )
                DeXMenuAction(
                    R.drawable.ic_apps,
                    if (onDesktop) "Remove from desktop" else "Add to desktop",
                    "Place it on the invisible desktop grid",
                    onToggleDesktop,
                )
                DeXMenuAction(R.drawable.ic_settings, "App info", "System app settings", onAppInfo)
                Spacer(Modifier.height(8.dp))
                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Close") }
            }
        }
    }
}

@Composable
private fun DeXMenuAction(icon: Int, title: String, detail: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun DeXWallpaperDialog(
    current: DeXWallpaper,
    onPick: (DeXWallpaper) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 6.dp,
            modifier = Modifier.width(520.dp),
        ) {
            Column(Modifier.padding(20.dp)) {
                Text(
                    "Desktop wallpaper",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Eight Material-styled wallpapers for Opensung DeX.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))
                DeXWallpaper.entries.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        row.forEach { wallpaper ->
                            val active = wallpaper == current
                            Surface(
                                onClick = { onPick(wallpaper) },
                                shape = RoundedCornerShape(20.dp),
                                color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                ),
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(10.dp),
                                ) {
                                    Box(
                                        Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(
                                                Brush.linearGradient(wallpaper.colors.map { Color(it) })
                                            )
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(wallpaper.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            wallpaper.detail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                        )
                                    }
                                }
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Done") }
            }
        }
    }
}

@Composable
fun DeXShortcutsDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 6.dp,
            modifier = Modifier.width(560.dp),
        ) {
            Column(
                Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_keyboard), contentDescription = null, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Keyboard shortcuts", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            "Intercepted globally by the module-enabled accessibility service while DeX mode is on.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                ShortcutLine("Win + Enter", "Home / Opensung DeX desktop")
                ShortcutLine("Win + Backspace", "Back")
                ShortcutLine("Win + Tab", "Recent apps")
                ShortcutLine("Alt + Tab", "Recent apps / switch windows")
                ShortcutLine("Win + D", "Show the DeX desktop")
                ShortcutLine("Win + E", "Open the app drawer")
                ShortcutLine("Win + /  or  F1", "Show this shortcut sheet")
                ShortcutLine("Win + N", "Notification shade")
                ShortcutLine("Win + L", "Lock the screen")
                Spacer(Modifier.height(10.dp))
                Text(
                    "On the desktop: arrow keys move the selection, Enter opens, Delete removes, Menu/right-click opens app actions, and typing a letter opens search with that letter.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))
                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Got it") }
            }
        }
    }
}

@Composable
private fun ShortcutLine(keys: String, action: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            Text(
                keys,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(action, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
