package dev.brick.opensung.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.brick.opensung.core.ThemeMode

/**
 * Advanced tab: the S Pen driver centre and Setup live together behind one clean switch
 * so the main navigation stays focused on daily S Pen tools.
 */
@Composable
fun AdvancedTab(
    state: ManagerState,
    onConfig: (String, String) -> Unit,
    onApplyConfig: (Map<String, String>) -> Unit,
    onReset: () -> Unit,
    onFixFingers: () -> Unit,
    onRefresh: () -> Unit,
    onTheme: (ThemeMode) -> Unit,
    onShowTouches: (Boolean) -> Unit,
    onQuickNoteInNotes: (Boolean) -> Unit,
    onAppColorTheme: (Boolean) -> Unit,
    onOpenNotes: () -> Unit,
    onReplaySetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var section by rememberSaveable { mutableIntStateOf(0) }
    Column(modifier.fillMaxSize()) {
        SegmentedOptions(
            options = listOf("Drivers", "Setup"),
            selectedIndex = section,
            onSelect = { section = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp),
        )
        AnimatedContent(
            targetState = section,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (fadeIn(tween(220)) + slideInHorizontally(tween(280)) { it / 10 * dir }).togetherWith(
                    fadeOut(tween(130)) + slideOutHorizontally(tween(190)) { -it / 12 * dir }
                )
            },
            label = "advanced-section",
        ) { page ->
            if (page == 0) {
                DriversTab(
                    state = state,
                    onConfig = onConfig,
                    onApplyConfig = onApplyConfig,
                    onReset = onReset,
                    onFixFingers = onFixFingers,
                    onRefresh = onRefresh,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                SettingsTab(
                    state = state,
                    onTheme = onTheme,
                    onShowTouches = onShowTouches,
                    onConfig = onConfig,
                    onQuickNoteInNotes = onQuickNoteInNotes,
                    onAppColorTheme = onAppColorTheme,
                    onOpenNotes = onOpenNotes,
                    onReplaySetup = onReplaySetup,
                    onRefresh = onRefresh,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
