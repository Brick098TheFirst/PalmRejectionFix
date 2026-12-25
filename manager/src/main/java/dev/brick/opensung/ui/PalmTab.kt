package dev.brick.opensung.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import dev.brick.opensung.R

@Composable
fun PalmTab(
    state: ManagerState,
    onToggle: (Boolean) -> Unit,
    onOpenExceptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.verticalScroll(rememberScrollState())) {
        SectionCard {
            ToggleRow(
                title = "Palm rejection",
                checked = state.enabled,
                onChange = onToggle,
                detail = state.palmSummary(),
            )
        }
        SectionCard {
            NavRow(
                title = "App exceptions",
                detail = "${state.prefs.exemptPalm.size} apps keep finger input",
                icon = painterResource(R.drawable.ic_apps),
                onClick = onOpenExceptions,
            )
        }
    }
}
