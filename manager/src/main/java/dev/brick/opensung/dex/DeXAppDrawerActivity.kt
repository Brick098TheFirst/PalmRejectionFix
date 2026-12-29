package dev.brick.opensung.dex

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import dev.brick.opensung.R
import dev.brick.opensung.core.AppEntry
import dev.brick.opensung.core.Apps
import dev.brick.opensung.core.DeXManager
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Store
import dev.brick.opensung.ui.OpensungTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The DeX app drawer and search. A translucent Material 3 panel over the desktop or
 * freeform window: type to search, use arrow keys and Enter, click apps to open them in
 * windows, and right-click / long-press for pin, desktop and fullscreen actions.
 */
class DeXAppDrawerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initialQuery = intent?.getStringExtra(EXTRA_QUERY).orEmpty()
        setContent {
            val context = this
            var prefs by remember { mutableStateOf(Store.load(context)) }
            OpensungTheme(
                mode = prefs.themeMode,
                palette = prefs.menuLook.takeIf { prefs.appColorTheme },
            ) {
                DeXAppDrawer(
                    prefs = prefs,
                    initialQuery = initialQuery,
                    onPrefsChange = { next ->
                        prefs = next
                        Thread { Store.save(context, next) }.start()
                    },
                    onClose = { finish() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
    }

    companion object {
        const val EXTRA_QUERY = "query"
    }
}

@Composable
private fun DeXAppDrawer(
    prefs: Prefs,
    initialQuery: String,
    onPrefsChange: (Prefs) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var query by remember { mutableStateOf(initialQuery) }
    var selected by remember { mutableIntStateOf(0) }
    var menuApp by remember { mutableStateOf<AppEntry?>(null) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) { runCatching { Apps.launchable(context) }.getOrDefault(emptyList()) }
    }
    LaunchedEffect(Unit) {
        delay(180)
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }

    val results = remember(apps, query) {
        val q = query.trim()
        if (q.isEmpty()) apps
        else apps.filter { it.label.contains(q, ignoreCase = true) || it.pkg.contains(q, ignoreCase = true) }
    }
    LaunchedEffect(results) {
        if (selected >= results.size) selected = (results.size - 1).coerceAtLeast(0)
    }

    fun launch(app: AppEntry, fullscreen: Boolean = false) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                DeXManager.launchApp(context, app.pkg, app.component, freeform = true, fullscreen = fullscreen)
            }
            if (!result.ok || result.message.isNotBlank()) {
                Toast.makeText(context, result.message.ifBlank { "Could not open ${app.label}" }, Toast.LENGTH_SHORT).show()
            }
            if (result.ok) onClose()
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.Escape -> {
                        onClose()
                        true
                    }
                    Key.Enter, Key.NumPadEnter -> {
                        results.getOrNull(selected)?.let { launch(it) }
                        true
                    }
                    Key.DirectionRight -> {
                        if (results.isNotEmpty()) selected = (selected + 1).coerceAtMost(results.lastIndex)
                        true
                    }
                    Key.DirectionLeft -> {
                        if (results.isNotEmpty()) selected = (selected - 1).coerceAtLeast(0)
                        true
                    }
                    Key.DirectionDown -> {
                        if (results.isNotEmpty()) selected = (selected + 4).coerceAtMost(results.lastIndex)
                        true
                    }
                    Key.DirectionUp -> {
                        if (results.isNotEmpty()) selected = (selected - 4).coerceAtLeast(0)
                        true
                    }
                    else -> false
                }
            },
    ) {
        // Click outside the panel closes the drawer.
        Box(
            Modifier
                .fillMaxSize()
                .clickable(onClick = onClose)
        )

        Surface(
            shape = RoundedCornerShape(34.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            tonalElevation = 8.dp,
            shadowElevation = 16.dp,
            modifier = Modifier
                .widthIn(max = 1040.dp)
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp)
                .heightIn(max = 760.dp),
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Opensung DeX",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            if (query.isBlank()) "All apps · click to open in a window" else "${results.size} result${if (results.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = "Close app drawer")
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        selected = 0
                    },
                    singleLine = true,
                    placeholder = { Text("Search apps…") },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.ic_search), contentDescription = null, modifier = Modifier.size(20.dp))
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(painterResource(R.drawable.ic_close), contentDescription = "Clear search", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        results.getOrNull(selected)?.let { launch(it) }
                    }),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Right-click or hold an app to pin it, add it to the desktop or open it fullscreen. Arrow keys + Enter work with a keyboard.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                )
                Spacer(Modifier.height(8.dp))

                if (results.isEmpty()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                    ) {
                        Text("No apps match “$query”", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Try a shorter name, or clear the search to see every installed app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 112.dp),
                        contentPadding = PaddingValues(vertical = 4.dp, horizontal = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(results, key = { _, app -> app.pkg }) { index, app ->
                            val active = index == selected
                            val pinned = app.pkg in prefs.dexPinned
                            val onDesktop = app.pkg in prefs.dexDesktop
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(
                                    1.dp,
                                    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                ),
                                modifier = Modifier
                                    .height(116.dp)
                                    .combinedClickable(
                                        onClick = {
                                            selected = index
                                            launch(app)
                                        },
                                        onLongClick = {
                                            selected = index
                                            menuApp = app
                                        },
                                    )
                                    .onSecondaryClick {
                                        selected = index
                                        menuApp = app
                                    },
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                                ) {
                                    Box {
                                        DeXAppIcon(entry = app, size = 48.dp)
                                        if (pinned || onDesktop) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp),
                                            ) {
                                                if (pinned) {
                                                    Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                                                }
                                                if (onDesktop) {
                                                    Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary))
                                                }
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        app.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    menuApp?.let { app ->
        DeXAppMenu(
            app = app,
            pinned = app.pkg in prefs.dexPinned,
            onDesktop = app.pkg in prefs.dexDesktop,
            onOpenWindow = {
                menuApp = null
                launch(app, false)
            },
            onOpenFullscreen = {
                menuApp = null
                launch(app, true)
            },
            onTogglePin = {
                val next = if (app.pkg in prefs.dexPinned) prefs.dexPinned - app.pkg
                else (prefs.dexPinned + app.pkg).distinct()
                onPrefsChange(prefs.copy(dexPinned = next))
                menuApp = null
            },
            onToggleDesktop = {
                val next = if (app.pkg in prefs.dexDesktop) prefs.dexDesktop - app.pkg
                else (prefs.dexDesktop + app.pkg).distinct()
                onPrefsChange(prefs.copy(dexDesktop = next))
                menuApp = null
            },
            onAppInfo = {
                menuApp = null
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${app.pkg}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            },
            onDismiss = { menuApp = null },
        )
    }
}
