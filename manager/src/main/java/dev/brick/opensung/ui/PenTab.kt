package dev.brick.opensung.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.brick.opensung.R
import dev.brick.opensung.core.Gesture
import dev.brick.opensung.core.Prefs

/**
 * Pen controls: what the side button does, directional button swipes, and the draw test.
 *
 * Gesture actions are edited in the same picker as menu slots, so an app, a capture tool
 * or a system key can be assigned anywhere without learning a second UI.
 */
@Composable
fun PenTab(
    prefs: Prefs,
    state: ManagerState,
    onEditGesture: (Gesture) -> Unit,
    onOpenDrawTest: () -> Unit,
    onConfig: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val config = state.config
    val swipesOn = config["pen_swipes"]?.let { it != "0" } ?: true
    val secondary = (0 until 4).map { Gesture.entries[it] }
    val swipes = (4 until Gesture.entries.size).map { Gesture.entries[it] }

    PageScroller(modifier) {
        // --- hero status ----------------------------------------------------
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.tertiaryContainer,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBadge(
                    icon = painterResource(R.drawable.ic_stylus),
                    size = 48,
                    container = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "S Pen toolkit",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    Text(
                        text = "Tap, hold and swipe actions use raw pen input — no Bluetooth remote needed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f),
                    )
                    Spacer(Modifier.height(8.dp))
                    StatusBadge(
                        text = state.penButton(),
                        container = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
                        content = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
        }

        // --- button gestures -------------------------------------------------
        SectionCard(title = "Pen button") {
            Gesture.entries.take(4).forEach { gesture ->
                val action = prefs.action(gesture)
                NavRow(
                    title = gesture.title,
                    detail = actionTitle(action),
                    icon = painterResource(actionIcon(action)),
                    trailing = if (action.type.isEmpty()) "Unassigned" else "Edit",
                    onClick = { onEditGesture(gesture) },
                )
            }
            Note(
                "Tap, double/triple tap and hold are timed by the daemon. A mapped action " +
                    "runs only when the app in front is not in the pen-button exception list."
            )
        }

        // --- directional button swipes --------------------------------------
        SectionCard(title = "Air-style swipes") {
            ToggleRow(
                title = "Hold button + move pen",
                checked = swipesOn,
                onChange = { onConfig("pen_swipes", if (it) "1" else "0") },
                detail = "Works with passive EMR and Bluetooth pens: hold the side button, then swipe across the digitiser.",
                icon = painterResource(R.drawable.ic_stylus),
            )
            if (swipesOn) {
                Spacer(Modifier.height(4.dp))
                swipes.forEach { gesture ->
                    val action = prefs.action(gesture)
                    NavRow(
                        title = gesture.title,
                        detail = actionTitle(action),
                        icon = painterResource(actionIcon(action)),
                        trailing = if (action.type.isEmpty()) "Unassigned" else "Edit",
                        onClick = { onEditGesture(gesture) },
                    )
                }
                Note(
                    "One swipe fires one action per press. Moving half a swipe cancels Hold, " +
                        "so directional actions and hold never fire together by accident."
                )
            }
        }

        // --- gesture tuning --------------------------------------------------
        SectionCard(title = "Gesture tuning") {
            val tapIndex = TAP_OPTIONS.indexOfFirst { it.value == config["tap_ms"] }.coerceAtLeast(1)
            val holdIndex = HOLD_OPTIONS.indexOfFirst { it.value == config["hold_ms"] }.coerceAtLeast(1)
            val gapIndex = GAP_OPTIONS.indexOfFirst { it.value == config["multi_gap_ms"] }.coerceAtLeast(1)
            val swipeIndex = SWIPE_OPTIONS.indexOfFirst { it.value == config["swipe_distance_pct"] }.coerceAtLeast(1)

            SectionTitle("Tap length")
            SegmentedOptions(
                options = TAP_OPTIONS.map { it.title },
                selectedIndex = tapIndex,
                onSelect = { onConfig("tap_ms", TAP_OPTIONS[it].value) },
            )
            Spacer(Modifier.height(4.dp))
            SectionTitle("Hold time")
            SegmentedOptions(
                options = HOLD_OPTIONS.map { it.title },
                selectedIndex = holdIndex,
                onSelect = { onConfig("hold_ms", HOLD_OPTIONS[it].value) },
            )
            Spacer(Modifier.height(4.dp))
            SectionTitle("Multi-tap gap")
            SegmentedOptions(
                options = GAP_OPTIONS.map { it.title },
                selectedIndex = gapIndex,
                onSelect = { onConfig("multi_gap_ms", GAP_OPTIONS[it].value) },
            )
            Spacer(Modifier.height(4.dp))
            SectionTitle("Swipe distance")
            SegmentedOptions(
                options = SWIPE_OPTIONS.map { it.title },
                selectedIndex = swipeIndex,
                onSelect = { onConfig("swipe_distance_pct", SWIPE_OPTIONS[it].value) },
            )
            Spacer(Modifier.height(6.dp))
            Note("The daemon restarts once after a change. Shorter swipes react sooner; longer swipes are harder to trigger by accident while writing.")
        }

        // --- test ------------------------------------------------------------
        SectionCard(title = "Verify it works") {
            NavRow(
                title = "Draw test",
                detail = "Pen draws, a finger must not. Counts any touch that leaks through.",
                icon = painterResource(R.drawable.ic_touch),
                trailing = "Open",
                onClick = onOpenDrawTest,
            )
        }
    }
}

fun actionIcon(action: dev.brick.opensung.core.Slot): Int = when (action.type) {
    "app" -> R.drawable.ic_apps
    "screenshot", "select" -> R.drawable.ic_screenshot
    "write", "key" -> R.drawable.ic_touch
    "note", "notes" -> R.drawable.ic_pen
    "menu" -> R.drawable.ic_apps
    "palm" -> R.drawable.ic_palm
    "magnifier" -> R.drawable.ic_magnifier
    "aircommand" -> R.drawable.ic_aircommand
    "goodlock" -> R.drawable.ic_goodlock
    else -> R.drawable.ic_stylus
}

fun actionTitle(action: dev.brick.opensung.core.Slot): String = when (action.type) {
    "app" -> action.label.ifBlank { action.value }
    "screenshot" -> "Screenshot"
    "select" -> "Smart select"
    "write" -> "Screen write"
    "note" -> "Quick note"
    "notes" -> "Opensung note"
    "key" -> dev.brick.opensung.core.PenButton.keyTitle(action.value)
    "menu" -> "Pen menu"
    "palm" -> "Palm rejection"
    "magnifier" -> "Magnifier"
    "aircommand" -> "Air Command"
    "goodlock" -> "Good Lock"
    else -> "Nothing"
}

internal val TAP_OPTIONS = listOf(
    ConfigOption("Fast", "180", "180 ms: quick taps register as taps even when brief."),
    ConfigOption("Normal", "250", "250 ms: the default balance for side-button taps."),
    ConfigOption("Relaxed", "400", "400 ms: a slower press still counts as a tap."),
)

internal val HOLD_OPTIONS = listOf(
    ConfigOption("Short", "450", "450 ms hold: reacts quickly to a long press."),
    ConfigOption("Normal", "600", "600 ms hold: the default long-press delay."),
    ConfigOption("Long", "900", "900 ms hold: harder to trigger while gripping the pen."),
)

internal val GAP_OPTIONS = listOf(
    ConfigOption("Tight", "250", "250 ms: double and triple taps must be quick."),
    ConfigOption("Normal", "350", "350 ms: the default gap between taps."),
    ConfigOption("Wide", "500", "500 ms: forgiving double and triple taps."),
)

internal val SWIPE_OPTIONS = listOf(
    ConfigOption("Short", "4", "4% of the digitiser: a small flick fires the action."),
    ConfigOption("Normal", "7", "7% of the digitiser: the default swipe distance."),
    ConfigOption("Wide", "12", "12% of the digitiser: needs a deliberate swipe."),
)
