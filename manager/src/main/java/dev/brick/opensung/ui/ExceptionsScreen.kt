package dev.brick.opensung.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brick.opensung.R
import dev.brick.opensung.core.Apps
import dev.brick.opensung.core.Prefs

/**
 * Per-app exceptions. Palm rejection is enforced by the daemon; pen-button and capture
 * gestures are enforced by the app. Keeping the lists separate lets a drawing app keep
 * finger input without disabling the pen button there.
 */
@Composable
fun ExceptionsScreen(
    prefs: Prefs,
    onChange: (Prefs) -> Unit,
    onAdd: (forButton: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    FullScreenDialog(title = "App exceptions", onDismiss = onDismiss) { modifier ->
        Column(
            modifier
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            Note(
                "Apps listed under palm rejection keep normal finger input while the pen " +
                    "hovers. Apps listed under pen actions ignore pen-button, swipe and menu " +
                    "gestures while in front."
            )
            SectionCard(title = "Keep finger input (palm rejection)") {
                PackageList(
                    packages = prefs.exemptPalm,
                    empty = "No palm-rejection exceptions yet.",
                    onRemove = { pkg -> onChange(prefs.copy(exemptPalm = prefs.exemptPalm - pkg)) },
                )
                FilledTonalButton(
                    onClick = { onAdd(false) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) { Text("Add app") }
            }
            SectionCard(title = "Ignore pen gestures") {
                PackageList(
                    packages = prefs.exemptButton,
                    empty = "No pen-gesture exceptions yet.",
                    onRemove = { pkg -> onChange(prefs.copy(exemptButton = prefs.exemptButton - pkg)) },
                )
                FilledTonalButton(
                    onClick = { onAdd(true) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) { Text("Add app") }
            }
        }
    }
}

@Composable
private fun PackageList(packages: List<String>, empty: String, onRemove: (String) -> Unit) {
    if (packages.isEmpty()) {
        Text(
            text = empty,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
        )
        return
    }
    val context = LocalContext.current
    packages.forEach { pkg ->
        PackageRow(
            label = Apps.entry(context, pkg)?.label ?: pkg,
            packageName = pkg,
            onRemove = { onRemove(pkg) },
        )
    }
}

@Composable
private fun PackageRow(label: String, packageName: String, onRemove: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(icon = painterResource(R.drawable.ic_apps))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onRemove) { Text("Remove") }
        }
    }
}
