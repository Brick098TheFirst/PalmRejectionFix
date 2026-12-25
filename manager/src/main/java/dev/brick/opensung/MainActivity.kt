package dev.brick.opensung

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import dev.brick.opensung.core.AppEntry
import dev.brick.opensung.core.Apps
import dev.brick.opensung.core.Gesture
import dev.brick.opensung.core.ModuleConfig
import dev.brick.opensung.core.PenButton
import dev.brick.opensung.core.Pointer
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Root
import dev.brick.opensung.core.Slot
import dev.brick.opensung.core.Store
import dev.brick.opensung.overlay.HoverService
import dev.brick.opensung.ui.ActionPicker
import dev.brick.opensung.ui.AppPicker
import dev.brick.opensung.ui.ExceptionsScreen
import dev.brick.opensung.ui.ManagerScreen
import dev.brick.opensung.ui.ManagerState
import dev.brick.opensung.ui.OpensungTheme
import dev.brick.opensung.ui.PenButtonScreen
import dev.brick.opensung.ui.PointerScreen
import dev.brick.opensung.ui.RootState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which sub-screen is open, if any. */
private sealed interface Screen {
    data object Pointer : Screen
    data object Buttons : Screen
    data object Exceptions : Screen
    data class SlotPicker(val index: Int) : Screen
    data class ActionPickerFor(val gesture: Gesture) : Screen
    data class GestureApp(val gesture: Gesture) : Screen
    data class ExemptApp(val forButton: Boolean) : Screen
}

/**
 * The manager, and nothing else: every slow thing (root, files, package list)
 * runs off the main thread and lands back on it as state.
 */
class MainActivity : ComponentActivity() {

    private var state by mutableStateOf(ManagerState())
    private var apps by mutableStateOf<List<AppEntry>>(emptyList())
    // a plain var would not trigger recomposition
    private var screen by mutableStateOf<Screen?>(null)
    private var calibrating by mutableStateOf(false)
    private var calibrateMessage by mutableStateOf<String?>(null)

    private val pickImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { Pointer.saveImage(this@MainActivity, uri) }
            if (ok) {
                savePrefs(
                    state.prefs.copy(pointerKind = dev.brick.opensung.core.PointerKind.IMAGE, pointerEnabled = true)
                )
                toast("Pointer image saved")
            } else {
                toast("That file is not an image the app can read")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // No permission dialogs: the module installs this app with -g and grants
        // SYSTEM_ALERT_WINDOW / START_FOREGROUND / GET_USAGE_STATS through appops as
        // root, so the overlay, the notification and the foreground detection are
        // already allowed here.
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
                    onOpenPointer = { screen = Screen.Pointer },
                    onOpenButtons = { screen = Screen.Buttons },
                    onOpenExceptions = { screen = Screen.Exceptions },
                )

                when (val current = screen) {
                    Screen.Pointer -> PointerScreen(
                        prefs = state.prefs,
                        onChange = { savePrefs(it) },
                        onPickImage = { pickImage.launch(arrayOf("image/*")) },
                        onDismiss = { screen = null },
                    )

                    Screen.Buttons -> PenButtonScreen(
                        prefs = state.prefs,
                        calibrating = calibrating,
                        calibrateMessage = calibrateMessage,
                        onCalibrate = { calibrate() },
                        onEditAction = { gesture -> screen = Screen.ActionPickerFor(gesture) },
                        onDismiss = { screen = null },
                    )

                    Screen.Exceptions -> ExceptionsScreen(
                        prefs = state.prefs,
                        onChange = { savePrefs(it) },
                        onAdd = { forButton -> screen = Screen.ExemptApp(forButton) },
                        onDismiss = { screen = null },
                    )

                    is Screen.ActionPickerFor -> ActionPicker(
                        gesture = current.gesture,
                        current = state.prefs.action(current.gesture),
                        onPick = { slot ->
                            setPenAction(current.gesture, slot)
                            screen = Screen.Buttons
                        },
                        onPickApp = { screen = Screen.GestureApp(current.gesture) },
                        onDismiss = { screen = Screen.Buttons },
                    )

                    is Screen.GestureApp -> AppPicker(
                        apps = apps,
                        onPick = { entry ->
                            setPenAction(
                                current.gesture,
                                Slot(type = "app", value = entry.pkg, label = entry.label),
                            )
                            screen = Screen.Buttons
                        },
                        onDismiss = { screen = Screen.Buttons },
                    )

                    is Screen.ExemptApp -> AppPicker(
                        apps = apps,
                        onPick = { entry ->
                            addExempt(entry.pkg, current.forButton)
                            screen = Screen.Exceptions
                        },
                        onDismiss = { screen = Screen.Exceptions },
                    )

                    is Screen.SlotPicker -> AppPicker(
                        apps = apps,
                        onPick = { entry ->
                            assignApp(current.index, entry)
                            screen = null
                        },
                        onDismiss = { screen = null },
                    )

                    null -> Unit
                }

                if (calibrating) {
                    AlertDialog(
                        onDismissRequest = { },
                        title = { Text("Listening for the button") },
                        text = {
                            Text(
                                "Hover the S Pen over the screen and press its side button " +
                                    "once. The app learns which key it sends, which is what makes " +
                                    "the remapping work on any pen."
                            )
                        },
                        confirmButton = { },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    // --- state ----------------------------------------------------------------

    private fun refresh() {
        lifecycleScope.launch {
            val fresh = withContext(Dispatchers.IO) {
                Store.invalidate()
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
            val ok = withContext(Dispatchers.IO) { ModuleConfig.setEnabled(on, cacheDir) }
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
        screen = Screen.SlotPicker(index)
        loadApps()
    }

    private fun loadApps() {
        lifecycleScope.launch {
            apps = withContext(Dispatchers.IO) { Apps.launchable(this@MainActivity) }
        }
    }

    private fun assignApp(index: Int, entry: AppEntry) {
        val slots = state.prefs.slots.toMutableList()
        while (slots.size < Prefs.SLOT_COUNT) slots.add(Slot())
        slots[index] = Slot(type = "app", value = entry.pkg, label = entry.label)
        savePrefs(state.prefs.copy(slots = slots.toList()))
    }

    private fun clearSlot(index: Int) {
        val slots = state.prefs.slots.toMutableList()
        if (index in slots.indices) slots[index] = Slot()
        savePrefs(state.prefs.copy(slots = slots.toList()))
    }

    private fun setPenAction(gesture: Gesture, slot: Slot) {
        val actions = HashMap(state.prefs.penActions)
        if (slot.type.isEmpty()) actions.remove(gesture.key) else actions[gesture.key] = slot
        savePrefs(state.prefs.copy(penActions = actions))
    }

    private fun addExempt(pkg: String, forButton: Boolean) {
        val prefs = state.prefs
        savePrefs(
            if (forButton) {
                prefs.copy(exemptButton = (prefs.exemptButton + pkg).distinct())
            } else {
                prefs.copy(exemptPalm = (prefs.exemptPalm + pkg).distinct())
            }
        )
    }

    // --- pen button -----------------------------------------------------------

    private fun calibrate() {
        calibrating = true
        calibrateMessage = null
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { PenButton.calibrate() }
            calibrating = false
            val code = result.code
            if (code == null) {
                calibrateMessage = "No button press seen. Hover the pen over the screen " +
                    "and press the side button while it listens."
            } else {
                val saved = withContext(Dispatchers.IO) { PenButton.saveCode(code, cacheDir) }
                calibrateMessage = if (saved) {
                    "Learned 0x%x - the daemon now listens for that key".format(code)
                } else {
                    "Learned 0x%x but config.conf could not be written".format(code)
                }
                savePrefs(state.prefs.copy(penButtonCode = code))
            }
        }
    }

    // --- permissions and service ----------------------------------------------

    private fun requestOverlay() {
        startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        )
    }

    private fun startHoverService() {
        if (!HoverService.canDraw(this)) {
            requestOverlay()
            return
        }
        HoverService.start(this)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
