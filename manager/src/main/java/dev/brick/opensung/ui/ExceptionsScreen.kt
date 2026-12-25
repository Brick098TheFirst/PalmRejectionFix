package dev.brick.opensung.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brick.opensung.core.Apps
import dev.brick.opensung.core.Prefs

/**
 * Per-app exceptions, kept separate for the two features they apply to.
 *
 * Palm rejection is enforced by the daemon (which reads the list from the state
 * directory), the pen button by the app. An app that does its own palm rejection
 * usually wants the first and not the second, so they are two lists.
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
                .padding(horizontal = 20.dp)
        ) {
            SectionTitle(
                "Palm rejection",
                "These apps keep finger input while the pen hovers - for apps that do " +
                    "their own palm rejection and break when it is done twice.",
            )
            PackageList(
                packages = prefs.exemptPalm,
                onRemove = { pkg -> onChange(prefs.copy(exemptPalm = prefs.exemptPalm - pkg)) },
            )
            FilledTonalButton(
                onClick = { onAdd(false) },
                modifier = Modifier.padding(top = 8.dp),
            ) { Text("Add app") }

            Spacer(Modifier.height(20.dp))
            SectionTitle(
                "Pen button",
                "The pen button does nothing in these apps, so a tap while writing in " +
                    "them cannot fire an action by accident.",
            )
            PackageList(
                packages = prefs.exemptButton,
                onRemove = { pkg -> onChange(prefs.copy(exemptButton = prefs.exemptButton - pkg)) },
            )
            FilledTonalButton(
                onClick = { onAdd(true) },
                modifier = Modifier.padding(top = 8.dp),
            ) { Text("Add app") }

            Spacer(Modifier.height(24.dp))
            Text(
                text = "Exceptions are checked when the pen arrives, so they take effect " +
                    "as soon as you switch apps.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PackageList(packages: List<String>, onRemove: (String) -> Unit) {
    val context = LocalContext.current
    if (packages.isEmpty()) {
        Text(
            text = "Nothing excluded yet.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        return
    }
    packages.forEach { pkg ->
        PackageRow(
            label = Apps.entry(context, pkg)?.label ?: pkg,
            packageName = pkg,
            onRemove = { onRemove(pkg) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PackageRow(label: String, packageName: String, onRemove: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    packageName,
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
