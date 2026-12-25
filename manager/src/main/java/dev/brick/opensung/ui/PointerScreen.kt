package dev.brick.opensung.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.brick.opensung.core.Pointer
import dev.brick.opensung.core.PointerKind
import dev.brick.opensung.core.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val SWATCHES = listOf(
    0xFFFFFFFF.toInt(),
    0xFF111111.toInt(),
    0xFF7C6CE0.toInt(),
    0xFF2BB6A8.toInt(),
    0xFFFF7043.toInt(),
    0xFFFFD54F.toInt(),
)

/**
 * The hover pointer: five drawn shapes, or whatever image the user drops in.
 *
 * The image path is the one that matters for people coming from the old
 * "custom cursor" modules: pick a PNG, and it is copied to the module's state
 * directory where it survives reboots, module updates and app reinstalls.
 */
@Composable
fun PointerScreen(
    prefs: Prefs,
    onChange: (Prefs) -> Unit,
    onPickImage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    val preview by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        null, prefs.pointerKind, prefs.pointerSizeDp, prefs.pointerStrokeDp, prefs.pointerColor
    ) {
        value = withContext(Dispatchers.IO) {
            Pointer.bitmap(context, prefs.copy(pointerSizeDp = 96))?.asImageBitmap()
        }
    }

    FullScreenDialog(title = "Hover pointer", onDismiss = onDismiss) { modifier ->
        Column(
            modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Show a pointer under the pen", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "A small cursor that follows the S Pen while it hovers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = prefs.pointerEnabled,
                    onCheckedChange = { onChange(prefs.copy(pointerEnabled = it)) },
                )
            }

            SectionTitle("Shape", "Drawn by the app, so it is always pixel sharp.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PointerKind.entries.take(3).forEach { kind ->
                    ChoiceChip(
                        text = kind.title,
                        selected = prefs.pointerKind == kind,
                        onClick = { onChange(prefs.copy(pointerKind = kind)) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PointerKind.entries.drop(3).forEach { kind ->
                    ChoiceChip(
                        text = kind.title,
                        selected = prefs.pointerKind == kind,
                        onClick = { onChange(prefs.copy(pointerKind = kind)) },
                    )
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .padding(top = 12.dp)
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerHighest,
                        MaterialTheme.shapes.large,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                val bitmap = preview
                if (bitmap != null) {
                    Image(bitmap = bitmap, contentDescription = "Pointer preview")
                } else {
                    Text(
                        "No image yet - upload one below",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SectionTitle("Size", "${prefs.pointerSizeDp} dp")
            Slider(
                value = prefs.pointerSizeDp.toFloat(),
                onValueChange = { onChange(prefs.copy(pointerSizeDp = it.toInt())) },
                valueRange = 8f..96f,
            )

            SectionTitle("Line width", "${prefs.pointerStrokeDp} dp")
            Slider(
                value = prefs.pointerStrokeDp.toFloat(),
                onValueChange = { onChange(prefs.copy(pointerStrokeDp = it.toInt())) },
                valueRange = 1f..10f,
            )

            SectionTitle("Colour")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SWATCHES.forEach { argb ->
                    val selected = prefs.pointerColor == argb
                    Box(
                        Modifier
                            .size(34.dp)
                            .background(Color(argb), CircleShape)
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                shape = CircleShape,
                            )
                            .clickable { onChange(prefs.copy(pointerColor = argb)) }
                    )
                }
            }

            SectionTitle(
                "Your own image",
                "Any PNG or JPG. It is copied into the module, so it survives reboots " +
                    "and updates - no separate cursor module needed.",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = {
                    onChange(prefs.copy(pointerKind = PointerKind.IMAGE))
                    onPickImage()
                }) { Text("Upload image") }
                if (prefs.pointerKind == PointerKind.IMAGE) {
                    TextButton(onClick = { onChange(prefs.copy(pointerKind = PointerKind.RING)) }) {
                        Text("Use a shape")
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
