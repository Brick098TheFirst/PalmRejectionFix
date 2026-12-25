package dev.brick.opensung

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import dev.brick.opensung.core.AppEntry
import dev.brick.opensung.core.Apps
import dev.brick.opensung.core.ModuleConfig
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Root
import dev.brick.opensung.core.Slot
import dev.brick.opensung.core.Store
import dev.brick.opensung.overlay.HoverService
import dev.brick.opensung.ui.AppPicker
import dev.brick.opensung.ui.ManagerScreen
import dev.brick.opensung.ui.ManagerState
import dev.brick.opensung.ui.OpensungTheme
import dev.brick.opensung.ui.RootState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The manager, and nothing else: every slow thing (root, files, package list) runs
 * off the main thread and lands back on it as state.
 */
class MainActivity : ComponentActivity() {

    private var state by mutableStateOf(ManagerState())
    private var apps by mutableStateOf<List<AppEntry>>(emptyList())
    // a plain var would not trigger recomposition: the picker would never open
    private var editingSlot by mutableStateOf<Int?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // No permission dialogs: the module installs this app with -g and grants
        // SYSTEM_ALERT_WINDOW / START_FOREGROUND through appops as root, so both
        // the overlay and the notification are already allowed here.
        setContent {
            OpensungTheme {
                ManagerScreen(
                    state = state,
                    onTogglePalmRejection = ::setPalmRejection,
                    onToggleIcon = { on -> savePrefs(state.prefs.copy(iconEnabled = on)) },
                    onEdge = { left -> savePrefs(state.prefs.copy(leftEdge = left)) },
                    onPosition = { fraction -> savePrefs(state.prefs.copy(verticalFraction = fraction)) },
                    onSlotClick = ::openPicker,
                    onClearSlot = { index -> clearSlot(index) },
                    onRefresh = { refresh() },
                    onRequestOverlay = ::requestOverlay,
                    onStartService = { startHoverService() },
                )
                editingSlot?.let { index ->
                    AppPicker(
                        apps = apps,
                        onPick = { entry -> assignApp(index, entry) },
                        onDismiss = { editingSlot = null },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        lifecycleScope.launch {
            val fresh = withContext(Dispatchers.IO) {
                val prefs = Store.load(this@MainActivity)
                val status = ModuleConfig.status()
                ManagerState(
                    enabled = ModuleConfig.enabled(),
                    prefs = prefs,
                    status = status,
                    daemonRunning = ModuleConfig.daemonRunning(),
                    canDraw = HoverService.canDraw(this@MainActivity),
                    rootState = if (Root.available()) RootState.Granted else RootState.Denied,
                    serviceRunning = HoverService.isRunning,
                )
            }
            state = fresh
        }
    }

    private fun setPalmRejection(on: Boolean) {
        state = state.copy(enabled = on) // instant feedback, corrected by refresh()
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                ModuleConfig.setEnabled(on, cacheDir)
            }
            if (!ok) state = state.copy(enabled = !on)
            refresh()
        }
    }

    private fun savePrefs(prefs: Prefs) {
        state = state.copy(prefs = prefs)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { Store.save(this@MainActivity, prefs) }
            HoverService.reload(this@MainActivity)
        }
    }

    private fun openPicker(index: Int) {
        editingSlot = index
        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) { Apps.launchable(this@MainActivity) }
            apps = list
        }
    }

    private fun assignApp(index: Int, entry: AppEntry) {
        val slots = state.prefs.slots.toMutableList()
        while (slots.size < Prefs.SLOT_COUNT) slots.add(Slot())
        slots[index] = Slot(type = "app", value = entry.pkg, label = entry.label)
        editingSlot = null
        savePrefs(state.prefs.copy(slots = slots.toList()))
    }

    private fun clearSlot(index: Int) {
        val slots = state.prefs.slots.toMutableList()
        if (index in slots.indices) slots[index] = Slot()
        savePrefs(state.prefs.copy(slots = slots.toList()))
    }

    private fun requestOverlay() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun startHoverService() {
        if (!HoverService.canDraw(this)) {
            requestOverlay()
            return
        }
        HoverService.start(this)
    }
}
