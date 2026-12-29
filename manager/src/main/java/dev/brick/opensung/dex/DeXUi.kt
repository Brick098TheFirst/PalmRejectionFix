package dev.brick.opensung.dex

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Window
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.drawable.toBitmap
import dev.brick.opensung.core.AppEntry
import dev.brick.opensung.core.DeXWallpaper
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.min

/** Wallpaper for the DeX desktop: Material gradient plus soft bloom shapes. */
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
            drawCircle(
                color = colors[2].copy(alpha = 0.42f),
                radius = min(size.width, size.height) * 0.52f,
                center = Offset(size.width * 0.78f, size.height * 0.18f),
            )
            drawCircle(
                color = colors[3].copy(alpha = 0.26f),
                radius = min(size.width, size.height) * 0.40f,
                center = Offset(size.width * 0.18f, size.height * 0.86f),
            )
            drawCircle(
                color = colors[1].copy(alpha = 0.34f),
                radius = min(size.width, size.height) * 0.62f,
                center = Offset(size.width * 0.10f, size.height * 0.10f),
            )
        }
    }
}

/** App icon from a [AppEntry] rendered once to a bitmap and cached. */
@Composable
fun DeXAppIcon(entry: AppEntry?, size: Dp, modifier: Modifier = Modifier) {
    val bitmap = remember(entry?.pkg) {
        runCatching { entry?.icon?.toBitmap(96, 96)?.asImageBitmap() }.getOrNull()
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(size),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = entry?.label,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                Icons.Rounded.Apps,
                contentDescription = entry?.label,
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(size * 0.72f),
            )
        }
    }
}

private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.consumeUntilRelease(
    id: androidx.compose.ui.input.pointer.PointerId,
) {
    while (true) {
        val event = awaitPointerEvent()
        event.changes.forEach { it.consume() }
        val change = event.changes.firstOrNull { it.id == id } ?: return
        if (!change.pressed) return
    }
}

/**
 * Clean tap / long-press / right-click handling for DeX tiles. Uses one gesture detector
 * so right-click, S Pen side button, long press and normal click never fight each other.
 */
fun Modifier.dexClickable(
    key: Any? = Unit,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    onSecondary: (() -> Unit)? = null,
): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (currentEvent.buttons.isSecondaryPressed || currentEvent.buttons.isTertiaryPressed) {
            if (onSecondary != null) onSecondary() else onLongPress?.invoke()
            consumeUntilRelease(down.id)
            return@awaitEachGesture
        }
        var longPressed = false
        val start = System.currentTimeMillis()
        while (true) {
            val event = if (!longPressed && onLongPress != null) {
                val remaining = (520L - (System.currentTimeMillis() - start)).coerceAtLeast(1L)
                withTimeoutOrNull(remaining) { awaitPointerEvent() }
            } else {
                awaitPointerEvent()
            }
            if (event == null) {
                longPressed = true
                onLongPress?.invoke()
                continue
            }
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                change.consume()
                if (!longPressed) onClick()
                break
            }
            change.consume()
        }
    }
}

/**
 * Tap, drag, long-press and right-click for desktop icons. A drag starts as soon as the
 * pointer passes touch slop, so icons can be dragged into grid cells immediately.
 */
fun Modifier.dexIconGestures(
    key: Any? = Unit,
    onTap: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: (Offset) -> Unit,
    onLongPress: () -> Unit,
    onSecondary: () -> Unit,
): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (currentEvent.buttons.isSecondaryPressed || currentEvent.buttons.isTertiaryPressed) {
            onSecondary()
            consumeUntilRelease(down.id)
            return@awaitEachGesture
        }
        var dragging = false
        var longPressed = false
        var total = Offset.Zero
        val start = System.currentTimeMillis()
        while (true) {
            val event = if (!dragging && !longPressed) {
                val remaining = (520L - (System.currentTimeMillis() - start)).coerceAtLeast(1L)
                withTimeoutOrNull(remaining) { awaitPointerEvent() }
            } else {
                awaitPointerEvent()
            }
            if (event == null) {
                longPressed = true
                onLongPress()
                continue
            }
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                change.consume()
                if (dragging) onDragEnd(total) else if (!longPressed) onTap()
                break
            }
            total += change.position - change.previousPosition
            if (!dragging && !longPressed && total.getDistance() > viewConfiguration.touchSlop) {
                dragging = true
                onDragStart()
            }
            if (dragging) onDrag(total)
            change.consume()
        }
    }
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
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 3.dp,
            modifier = Modifier.width(280.dp),
        ) {
            Column(Modifier.padding(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    DeXAppIcon(entry = app, size = 38.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        app.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                DeXMenuRow(Icons.Rounded.Window, "Open in window", onOpenWindow)
                DeXMenuRow(Icons.Rounded.Fullscreen, "Open fullscreen", onOpenFullscreen)
                DeXMenuRow(Icons.Rounded.PushPin, if (pinned) "Unpin from taskbar" else "Pin to taskbar", onTogglePin)
                DeXMenuRow(Icons.Rounded.DesktopWindows, if (onDesktop) "Remove from desktop" else "Add to desktop", onToggleDesktop)
                DeXMenuRow(Icons.Rounded.Settings, "App info", onAppInfo)
            }
        }
    }
}

@Composable
private fun DeXMenuRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(14.dp))
            Text(label, style = MaterialTheme.typography.bodyLarge)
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
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 3.dp,
            modifier = Modifier.width(460.dp),
        ) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Wallpaper",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }
                Spacer(Modifier.height(6.dp))
                DeXWallpaper.entries.chunked(4).forEach { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        row.forEach { wallpaper ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .dexClickable(key = wallpaper.key, onClick = { onPick(wallpaper) })
                                    .padding(4.dp),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(64.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Brush.linearGradient(wallpaper.colors.map { Color(it) })),
                                )
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    wallpaper.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (wallpaper == current) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DeXShortcutsDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 3.dp,
            modifier = Modifier.width(440.dp),
        ) {
            Column(
                Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Keyboard, contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Keyboard shortcuts",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }
                Spacer(Modifier.height(6.dp))
                ShortcutLine("Win + Enter", "Home")
                ShortcutLine("Win + Backspace", "Back")
                ShortcutLine("Win + Tab / Alt + Tab", "Recent apps")
                ShortcutLine("Win + D", "Desktop")
                ShortcutLine("Win + E", "All apps")
                ShortcutLine("Win + / or F1", "Shortcuts")
                ShortcutLine("Win + N", "Notifications")
                ShortcutLine("Win + L", "Lock screen")
                ShortcutLine("Win + Shift + Q", "Exit DeX")
            }
        }
    }
}

@Composable
private fun ShortcutLine(keys: String, action: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(9.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.width(170.dp),
        ) {
            Text(
                keys,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(action, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
