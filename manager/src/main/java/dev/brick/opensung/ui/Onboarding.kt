package dev.brick.opensung.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brick.opensung.R
import dev.brick.opensung.core.ButtonTheme
import dev.brick.opensung.core.EdgeShape
import dev.brick.opensung.core.EdgeTheme
import dev.brick.opensung.core.MenuAnimation
import dev.brick.opensung.core.MenuLayout
import dev.brick.opensung.core.MenuLook
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.ThemeMode
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val STEP_COUNT = 7

private val PAGE_ACCENTS = listOf(
    Color(0xFF6C5CE7),
    Color(0xFF0EA5A5),
    Color(0xFF7B3FE4),
    Color(0xFF0F6E8C),
    Color(0xFFD946EF),
    Color(0xFFE07A3F),
    Color(0xFF22A06B),
)

/**
 * Immersive first-run guided setup. Animated gradient backdrop, frosted glass cards,
 * live looping previews and controls that write straight into preferences.
 */
@Composable
fun OnboardingScreen(
    prefs: Prefs,
    palmEnabled: Boolean,
    config: Map<String, String>,
    notesInstalled: Boolean,
    notesVersion: String?,
    onPalmToggle: (Boolean) -> Unit,
    onUpdate: (Prefs) -> Unit,
    onConfig: (String, String) -> Unit,
    onOpenNotes: () -> Unit,
    onOpenEdgePanel: () -> Unit,
    onDone: () -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    fun go(next: Int) {
        step = next.coerceIn(0, STEP_COUNT - 1)
    }
    BackHandler(enabled = step > 0) { go(step - 1) }

    val accent by animateColorAsState(PAGE_ACCENTS[step % PAGE_ACCENTS.size], tween(600), label = "accent")
    val bg = MaterialTheme.colorScheme.background
    val transition = rememberInfiniteTransition(label = "onboarding-bg")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse),
        label = "drift",
    )

    Surface(color = bg, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            // Animated ambient background blobs.
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(accent.copy(alpha = 0.26f), Color.Transparent),
                        center = Offset(w * (0.15f + 0.25f * drift), h * 0.12f),
                        radius = w * 0.65f,
                    ),
                    radius = w * 0.65f,
                    center = Offset(w * (0.15f + 0.25f * drift), h * 0.12f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(accent.copy(alpha = 0.18f), Color.Transparent),
                        center = Offset(w * (0.9f - 0.2f * drift), h * (0.72f + 0.1f * drift)),
                        radius = w * 0.75f,
                    ),
                    radius = w * 0.75f,
                    center = Offset(w * (0.9f - 0.2f * drift), h * (0.72f + 0.1f * drift)),
                )
            }

            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                // --- top bar ------------------------------------------------
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = CircleShape,
                            color = accent.copy(alpha = 0.16f),
                        ) {
                            Text(
                                "SETUP ${step + 1} / $STEP_COUNT",
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onDone) { Text("Skip") }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        repeat(STEP_COUNT) { index ->
                            val active = index <= step
                            Box(
                                Modifier
                                    .weight(if (index == step) 2.4f else 1f)
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (active) accent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                                    )
                                    .clickable { go(index) }
                            )
                        }
                    }
                }

                // --- pages --------------------------------------------------
                AnimatedContent(
                    targetState = step,
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        (
                            fadeIn(tween(260)) +
                                scaleIn(tween(360), initialScale = 0.94f) +
                                slideInHorizontally(tween(360)) { it / 5 * dir }
                            ).togetherWith(
                            fadeOut(tween(150)) +
                                scaleOut(tween(200), targetScale = 0.96f) +
                                slideOutHorizontally(tween(240)) { -it / 7 * dir }
                        )
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "onboarding-page",
                ) { page ->
                    when (page) {
                        0 -> WelcomePage(accent)
                        1 -> PalmPage(palmEnabled, config, onPalmToggle, onConfig, accent)
                        2 -> PenMenuPage(prefs, onUpdate, accent)
                        3 -> EdgePage(prefs, onUpdate, onOpenEdgePanel, accent)
                        4 -> AppearancePage(prefs, onUpdate, accent)
                        5 -> NotesPage(prefs, notesInstalled, notesVersion, onUpdate, onOpenNotes, accent)
                        else -> DonePage(prefs, palmEnabled, notesInstalled, accent)
                    }
                }

                // --- bottom navigation --------------------------------------
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    if (step > 0) {
                        FilledTonalButton(onClick = { go(step - 1) }) { Text("Back") }
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            if (step >= STEP_COUNT - 1) onDone() else go(step + 1)
                        }
                    ) {
                        Text(if (step >= STEP_COUNT - 1) "Open Opensung Manager" else "Next")
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            if (step >= STEP_COUNT - 1) Icons.Rounded.Check else Icons.Rounded.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun animateFloatAsStateCompat(target: Float): androidx.compose.runtime.State<Float> =
    androidx.compose.animation.core.animateFloatAsState(target, spring(dampingRatio = 0.8f, stiffness = 400f), label = "bar")

// --- shared page shell --------------------------------------------------------

@Composable
private fun PageLayout(
    accent: Color,
    hero: @Composable () -> Unit,
    controls: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 760.dp
        if (wide) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 22.dp, vertical = 6.dp),
            ) {
                Column(
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
                ) { hero() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                ) { controls() }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 6.dp),
            ) {
                hero()
                Spacer(Modifier.height(14.dp))
                controls()
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun GlassCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(vertical = 10.dp), content = content)
    }
}

@Composable
private fun PageHeading(title: String, subtitle: String, accent: Color) {
    Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Label(text: String, accent: Color? = null) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = accent ?: MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
    )
}

// --- page 0: welcome ----------------------------------------------------------

@Composable
private fun WelcomePage(accent: Color) {
    PageLayout(
        accent = accent,
        hero = { WelcomeHero(accent) },
        controls = {
            PageHeading(
                "Your S Pen, unlocked",
                "Palm rejection, a floating pen menu, a Samsung-style Edge panel and Opensung Notes — all tuned in one quick guided tour.",
                accent,
            )
            Spacer(Modifier.height(8.dp))
            GlassCard {
                WelcomeRow(R.drawable.ic_palm, "Palm rejection", "Fingers blocked while the pen hovers, with stuck-finger protection.")
                WelcomeRow(R.drawable.ic_apps, "12 menu shapes", "Ring, arc, cards, honeycomb, dock, pills and every layout between.")
                WelcomeRow(R.drawable.ic_brush, "21 colour themes • 22 animations", "Button finishes, menu palettes and playful entrance motion.")
                WelcomeRow(R.drawable.ic_apps, "Edge panel • 12 shapes • 17 themes", "Pull-out shortcuts and apps on either edge, with its own looks.")
                WelcomeRow(R.drawable.ic_pen, "Opensung Notes integration", "Quick Note, Smart Select and Screen Write save straight to Notes.")
            }
        },
    )
}

@Composable
private fun WelcomeHero(accent: Color) {
    val transition = rememberInfiniteTransition(label = "welcome")
    val pulse by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(tween(1900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse",
    )
    val orbit by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Restart),
        label = "orbit",
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(320.dp)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            repeat(4) { i ->
                val r = size.minDimension * (0.20f + i * 0.09f) * (0.96f + (pulse - 1f) * 0.8f)
                drawCircle(
                    color = accent.copy(alpha = 0.16f - i * 0.03f),
                    radius = r,
                    center = c,
                    style = Stroke(2.dp.toPx()),
                )
            }
        }
        // Orbiting feature chips.
        val chips = listOf(
            R.drawable.ic_palm to "Palm",
            R.drawable.ic_pen to "Notes",
            R.drawable.ic_touch to "Edge",
            R.drawable.ic_apps to "Menu",
        )
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val radius = minOf(maxWidth, maxHeight) * 0.38f
            chips.forEachIndexed { index, (icon, label) ->
                val angle = (orbit + index * 90f) * PI.toFloat() / 180f
                val x = maxWidth / 2f + radius * cos(angle)
                val y = maxHeight / 2f + radius * sin(angle)
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .graphicsLayer {
                            translationX = (x - 32.dp).toPx()
                            translationY = (y - 22.dp).toPx()
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(painterResource(icon), contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        // Central app mark.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(116.dp)
                .graphicsLayer {
                    scaleX = pulse
                    scaleY = pulse
                }
                .clip(RoundedCornerShape(36.dp))
                .background(
                    Brush.linearGradient(
                        listOf(accent, lerp(accent, Color(0xFFE45FA8), 0.55f), Color(0xFF2A1B5E))
                    )
                ),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_pen),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(60.dp),
            )
        }
    }
}

@Composable
private fun WelcomeRow(icon: Int, title: String, detail: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)),
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// --- page 1: palm rejection ---------------------------------------------------

@Composable
private fun PalmPage(
    palmEnabled: Boolean,
    config: Map<String, String>,
    onPalmToggle: (Boolean) -> Unit,
    onConfig: (String, String) -> Unit,
    accent: Color,
) {
    val penTypeIndex = PEN_TYPES.indexOfFirst { it.value == config["pen_type"] }.coerceAtLeast(0)
    PageLayout(
        accent = accent,
        hero = { PalmPreview(palmEnabled, accent) },
        controls = {
            PageHeading(
                "Palm rejection",
                "The module blocks finger touches while your S Pen hovers, so your resting hand never leaves stray marks.",
                accent,
            )
            GlassCard {
                ToggleRow(
                    title = "Block finger touch while pen hovers",
                    checked = palmEnabled,
                    onChange = onPalmToggle,
                    icon = painterResource(R.drawable.ic_palm),
                    detail = if (palmEnabled) "Active — palms and off-hand taps are ignored while the pen is near." else "Off — fingers and palm both draw; the pen still works.",
                )
            }
            Spacer(Modifier.height(10.dp))
            GlassCard {
                Label("Your S Pen", accent)
                SegmentedOptions(
                    options = PEN_TYPES.map { it.title },
                    selectedIndex = penTypeIndex,
                    onSelect = { onConfig("pen_type", PEN_TYPES[it].value) },
                )
                Note(PEN_TYPES[penTypeIndex].detail)
                Spacer(Modifier.height(4.dp))
            }
        },
    )
}

@Composable
private fun PalmPreview(enabled: Boolean, accent: Color) {
    val transition = rememberInfiniteTransition(label = "palm")
    val penX by transition.animateFloat(
        initialValue = 0.24f,
        targetValue = 0.70f,
        animationSpec = infiniteRepeatable(tween(3000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "penX",
    )
    val palm by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "palm",
    )
    val shield by transition.animateFloat(
        initialValue = 0.7f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "shield",
    )
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = Color(0xFF12172B),
        modifier = Modifier.fillMaxWidth().height(270.dp),
    ) {
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF111A33), Color(0xFF251C46), Color(0xFF3B2A5E))))) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                // Paper page.
                drawRoundRect(
                    color = Color(0xFFF8F5EE),
                    topLeft = Offset(w * 0.08f, h * 0.09f),
                    size = Size(w * 0.84f, h * 0.82f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(22.dp.toPx()),
                )
                repeat(5) { i ->
                    val y = h * (0.20f + i * 0.12f)
                    drawLine(
                        color = Color(0xFFCBD5E1).copy(alpha = 0.5f),
                        start = Offset(w * 0.15f, y),
                        end = Offset(w * 0.85f, y),
                        strokeWidth = 1.2.dp.toPx(),
                    )
                }
                // Pen stroke.
                val penPts = listOf(
                    Offset(w * (0.18f + penX * 0.25f), h * 0.34f),
                    Offset(w * (0.25f + penX * 0.35f), h * 0.43f),
                    Offset(w * (0.34f + penX * 0.35f), h * 0.51f),
                    Offset(w * (0.42f + penX * 0.30f), h * 0.44f),
                )
                for (i in 0 until penPts.size - 1) {
                    drawLine(
                        color = accent,
                        start = penPts[i],
                        end = penPts[i + 1],
                        strokeWidth = 6.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                // Pen dot + hover halo.
                val tip = penPts.last()
                drawCircle(accent.copy(alpha = 0.22f), radius = 18.dp.toPx(), center = tip)
                drawCircle(Color.White, radius = 5.dp.toPx(), center = tip)
                // Palm blob approaching the page.
                val px = w * (0.68f + 0.12f * palm)
                val py = h * (0.74f - 0.06f * palm)
                drawCircle(
                    color = if (enabled) Color(0xFFEF6C6C).copy(alpha = (0.45f - palm * 0.25f).coerceAtLeast(0.12f))
                    else Color(0xFFEF6C6C).copy(alpha = 0.55f),
                    radius = 42.dp.toPx(),
                    center = Offset(px, py),
                )
                if (!enabled) {
                    drawCircle(Color(0xFFEF6C6C).copy(alpha = 0.25f), radius = 58.dp.toPx(), center = Offset(px - 18.dp.toPx(), py - 30.dp.toPx()))
                }
                if (enabled) {
                    drawCircle(
                        color = accent.copy(alpha = 0.55f),
                        radius = 54.dp.toPx() * shield,
                        center = Offset(px, py),
                        style = Stroke(3.dp.toPx()),
                    )
                }
            }
            // Status pill.
            Surface(
                shape = CircleShape,
                color = if (enabled) accent.copy(alpha = 0.92f) else Color(0xFFEF6C6C).copy(alpha = 0.92f),
                modifier = Modifier.align(Alignment.TopStart).padding(14.dp),
            ) {
                Text(
                    if (enabled) "Palm blocked ✓" else "Palm draws",
                    color = if (enabled && accent.luminance() > 0.55f) Color.Black else Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            // Pen glyph near the tip.
            Surface(
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.16f),
                modifier = Modifier.align(Alignment.BottomStart).padding(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_stylus), contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("S Pen hovering", color = Color.White, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

// --- page 2: pen button & menu ------------------------------------------------

@Composable
private fun PenMenuPage(prefs: Prefs, onUpdate: (Prefs) -> Unit, accent: Color) {
    PageLayout(
        accent = accent,
        hero = { PenMenuPreview(prefs, accent) },
        controls = {
            PageHeading(
                "Pen button & menu",
                "Choose the floating button finish, menu shape and entrance animation. Everything updates live in the preview.",
                accent,
            )
            GlassCard {
                Label("Button finish • ${ButtonTheme.entries.size}", accent)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    ButtonTheme.entries.forEach { theme ->
                        val selected = theme == prefs.buttonTheme
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onUpdate(prefs.copy(buttonTheme = theme)) }
                                .padding(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .border(
                                        width = if (selected) 2.dp else 0.dp,
                                        color = if (selected) accent else Color.Transparent,
                                        shape = CircleShape,
                                    )
                                    .padding(2.dp)
                            ) {
                                ButtonThemeSwatch(theme = theme, size = 44, halo = prefs.iconGlow)
                            }
                            Text(
                                theme.title,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
            Spacer(Modifier.height(10.dp))
            GlassCard {
                Label("Menu shape • ${MenuLayout.entries.size}", accent)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    MenuLayout.entries.forEach { layout ->
                        SelectChip(
                            text = layout.title,
                            selected = layout == prefs.menuLayout,
                            accent = accent,
                            onClick = { onUpdate(prefs.copy(menuLayout = layout)) },
                        )
                    }
                }
                Text(
                    layoutDetailForOnboarding(prefs.menuLayout),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                )
                if (prefs.menuLayout.hasLabels) {
                    ToggleRow(
                        title = "Show names",
                        checked = prefs.menuText,
                        onChange = { onUpdate(prefs.copy(menuText = it)) },
                        detail = "Draw app and action names in ${prefs.menuLayout.title}.",
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            GlassCard {
                Label("Entrance animation • ${MenuAnimation.entries.size}", accent)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    MenuAnimation.entries.forEach { animation ->
                        SelectChip(
                            text = animation.title,
                            selected = animation == prefs.menuAnimation,
                            accent = accent,
                            onClick = { onUpdate(prefs.copy(menuAnimation = animation)) },
                        )
                    }
                }
                Text(
                    prefs.menuAnimation.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                )
            }
        },
    )
}

@Composable
private fun SelectChip(text: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) accent else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (selected) {
            if (accent.luminance() > 0.55f) Color.Black else Color.White
        } else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun PenMenuPreview(prefs: Prefs, accent: Color) {
    val look = prefs.menuLook
    val plate = Color(look.plate.toInt())
    val glyph = Color(look.glyph.toInt())
    val lookAccent = Color(look.accent.toInt())
    val replayKey = listOf(prefs.menuAnimation, prefs.menuLayout, prefs.menuLook, prefs.buttonTheme, prefs.menuText)
    val anim = remember { Animatable(1f) }
    LaunchedEffect(replayKey) {
        while (true) {
            anim.snapTo(0f)
            anim.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 230f))
            delay(1500)
        }
    }
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth().height(290.dp),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF14192E), lerp(Color(0xFF14192E), accent, 0.35f), Color(0xFF2B2148))
                    )
                )
                .padding(14.dp)
        ) {
            // Subtle wallpaper dots.
            Row(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.align(Alignment.TopStart).padding(top = 8.dp, start = 4.dp),
            ) {
                repeat(3) { i ->
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = if (i == 1) 0.14f else 0.07f))
                    )
                }
            }
            // Floating pen button near the left edge.
            val buttonPulse = rememberInfiniteTransition(label = "btn")
            val pulse by buttonPulse.animateFloat(
                initialValue = 0.94f,
                targetValue = 1.06f,
                animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                label = "pulse",
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 6.dp)
                    .graphicsLayer {
                        scaleX = pulse
                        scaleY = pulse
                    }
            ) {
                ButtonThemeSwatch(theme = prefs.buttonTheme, size = 62, halo = prefs.iconGlow)
            }
            // Menu stage to the right of the button.
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(start = 62.dp, end = 2.dp)
                    .fillMaxWidth()
                    .height(250.dp)
                    .graphicsLayer {
                        val t = anim.value
                        val transform = menuPreviewTransform(prefs.menuAnimation, t)
                        alpha = transform.alpha
                        scaleX = transform.scaleX
                        scaleY = transform.scaleY
                        rotationZ = transform.rotation
                        rotationX = transform.rotationX
                        rotationY = transform.rotationY
                        translationX = transform.dx
                        translationY = transform.dy
                        transformOrigin = TransformOrigin(0.3f, 0.5f)
                    }
            ) {
                SampleMenu(
                    layout = prefs.menuLayout,
                    plate = plate,
                    glyph = glyph,
                    accent = lookAccent,
                    showLabels = prefs.menuText,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // Floating label.
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.28f),
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 2.dp),
            ) {
                Text(
                    "${prefs.menuLayout.title} • ${prefs.menuAnimation.title}",
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
}

private data class PreviewTransform(
    val alpha: Float = 1f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val rotation: Float = 0f,
    val rotationX: Float = 0f,
    val rotationY: Float = 0f,
    val dx: Float = 0f,
    val dy: Float = 0f,
)

private fun menuPreviewTransform(animation: MenuAnimation, t: Float): PreviewTransform {
    val overshoot = 1f + 0.18f * sin(t * PI.toFloat() * 2f) * (1f - t * 0.4f)
    return when (animation) {
        MenuAnimation.SCALE -> PreviewTransform(scaleX = 0.3f + 0.7f * t, scaleY = 0.3f + 0.7f * t)
        MenuAnimation.FADE -> PreviewTransform(alpha = t, scaleX = 0.9f + 0.1f * t, scaleY = 0.9f + 0.1f * t)
        MenuAnimation.SLIDE -> PreviewTransform(dx = -(1f - t) * 90f)
        MenuAnimation.DROP -> PreviewTransform(dy = -(1f - t) * 80f, alpha = t.coerceAtLeast(0.2f))
        MenuAnimation.POP -> PreviewTransform(scaleX = (0.15f + 0.85f * t) * overshoot, scaleY = (0.15f + 0.85f * t) * overshoot)
        MenuAnimation.SPIN -> PreviewTransform(rotation = (1f - t) * -150f, scaleX = 0.3f + 0.7f * t, scaleY = 0.3f + 0.7f * t)
        MenuAnimation.FLIP -> PreviewTransform(rotationY = (1f - t) * 90f, scaleX = 0.8f + 0.2f * t)
        MenuAnimation.BOUNCE -> PreviewTransform(scaleX = 0.7f + 0.3f * t + 0.16f * (1f - t) * sin(t * 9f), scaleY = 1.2f - 0.2f * t)
        MenuAnimation.ZOOM -> PreviewTransform(scaleX = 1.7f - 0.7f * t, scaleY = 1.7f - 0.7f * t, alpha = t)
        MenuAnimation.SPIRAL -> PreviewTransform(rotation = (1f - t) * -90f, scaleX = 0.2f + 0.8f * t, scaleY = 0.2f + 0.8f * t)
        MenuAnimation.SWING -> PreviewTransform(rotation = (1f - t) * 22f, dx = -(1f - t) * 50f)
        MenuAnimation.UNFOLD -> PreviewTransform(scaleX = 0.1f + 0.9f * t, scaleY = 1f)

        MenuAnimation.MIST -> PreviewTransform(alpha = t * 0.9f + 0.1f * t, scaleX = 1.15f - 0.15f * t, scaleY = 1.15f - 0.15f * t)
        MenuAnimation.TYPEWRITER -> PreviewTransform(alpha = (t * 2.5f).coerceAtMost(1f), dy = (1f - t) * 12f)
        MenuAnimation.CASCADE -> PreviewTransform(dy = -(1f - t) * 110f, alpha = t.coerceAtLeast(0.15f))
        MenuAnimation.ORBIT -> PreviewTransform(rotation = (1f - t) * 180f, scaleX = 0.3f + 0.7f * t, scaleY = 0.3f + 0.7f * t)
        MenuAnimation.ELASTIC -> PreviewTransform(
            scaleX = (0.2f + 0.8f * t) * (1f + 0.3f * (1f - t) * sin(t * 14f)),
            scaleY = (0.2f + 0.8f * t) * (1f + 0.3f * (1f - t) * sin(t * 14f)),
        )
        MenuAnimation.FLY -> PreviewTransform(dx = -(1f - t) * 120f, rotation = (1f - t) * -25f, alpha = t.coerceAtLeast(0.2f))
        MenuAnimation.JELLY -> PreviewTransform(
            scaleX = 0.85f + 0.15f * t + 0.12f * (1f - t) * sin(t * 18f),
            scaleY = 0.85f + 0.15f * t - 0.12f * (1f - t) * sin(t * 18f),
        )
        MenuAnimation.FOLD -> PreviewTransform(rotationX = (1f - t) * 80f, scaleY = 0.4f + 0.6f * t)
        MenuAnimation.SHATTER -> PreviewTransform(
            alpha = (t * 2f).coerceAtMost(1f),
            dx = (1f - t) * (if (t < 0.5f) -30f else 30f) * 0.4f,
            rotation = (1f - t) * 14f,
        )
        MenuAnimation.RIPPLE -> PreviewTransform(alpha = t, scaleX = 0.6f + 0.4f * t + 0.12f * sin(t * 10f), scaleY = 0.6f + 0.4f * t)
    }
}

@Composable
private fun SampleMenu(
    layout: MenuLayout,
    plate: Color,
    glyph: Color,
    accent: Color,
    showLabels: Boolean,
    modifier: Modifier = Modifier,
) {
    val icons = listOf(
        R.drawable.ic_screenshot,
        R.drawable.ic_pen,
        R.drawable.ic_touch,
        R.drawable.ic_aircommand,
        R.drawable.ic_magnifier,
        R.drawable.ic_apps,
    )
    val names = listOf("Shot", "Note", "Write", "Air", "Zoom", "More")
    BoxWithConstraints(modifier) {
        val tight = maxWidth < 250.dp
        val cell = if (tight) 36.dp else 42.dp
        val labelSize = if (tight) 8 else 9
        when (layout) {
            MenuLayout.RADIAL, MenuLayout.FAN, MenuLayout.ARC -> {
                val count = 6
                val boxW = maxWidth
                val boxH = maxHeight
                val radius = (minOf(boxW, boxH) * 0.36f).coerceAtLeast(54.dp)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .size(cell * 0.9f)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.35f))
                    )
                    icons.forEachIndexed { index, icon ->
                        val angle = when (layout) {
                            MenuLayout.FAN -> {
                                val centre = PI
                                centre - PI / 2 + index * (PI / (count - 1))
                            }
                            MenuLayout.ARC -> PI + index * (PI / (count - 1))
                            else -> -PI / 2 + index * (2 * PI / count)
                        }
                        val x = boxW / 2f + radius * cos(angle).toFloat() - cell / 2f
                        val y = boxH / 2f + radius * sin(angle).toFloat() - cell / 2f
                        val dxPx = with(androidx.compose.ui.platform.LocalDensity.current) {
                            (x + cell / 2f - boxW / 2f).toPx()
                        }
                        val dyPx = with(androidx.compose.ui.platform.LocalDensity.current) {
                            (y + cell / 2f - boxH / 2f).toPx()
                        }
                        SampleIcon(
                            icon = icon,
                            glyph = glyph,
                            accent = accent,
                            size = cell,
                            modifier = Modifier.graphicsLayer {
                                translationX = dxPx
                                translationY = dyPx
                            }
                        )
                    }
                }
            }

            MenuLayout.LIST -> SampleCard(plate, modifier) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    icons.take(4).forEachIndexed { i, icon ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SampleIcon(icon, glyph, accent, 26.dp)
                            if (showLabels) {
                                Spacer(Modifier.width(8.dp))
                                Text(names[i], color = glyph, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }

            MenuLayout.CARDS -> SampleCard(plate, modifier) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    icons.take(4).chunked(2).forEachIndexed { rowIndex, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEachIndexed { colIndex, icon ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.width(58.dp)
                                ) {
                                    SampleIcon(icon, glyph, accent, 30.dp)
                                    if (showLabels) {
                                        Text(
                                            names[rowIndex * 2 + colIndex],
                                            color = glyph,
                                            fontSize = 9.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            MenuLayout.PILLS -> SampleCard(plate, modifier) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    icons.take(4).forEachIndexed { i, icon ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .width(140.dp)
                                .height(28.dp)
                                .clip(CircleShape)
                                .background(glyph.copy(alpha = 0.12f))
                                .padding(horizontal = 8.dp),
                        ) {
                            SampleIcon(icon, glyph, accent, 18.dp, plain = true)
                            if (showLabels) {
                                Spacer(Modifier.width(7.dp))
                                Text(names[i], color = glyph, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }

            MenuLayout.GRID -> SampleCard(plate, modifier) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    icons.take(4).chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { icon -> SampleIcon(icon, glyph, accent, cell) }
                        }
                    }
                }
            }

            MenuLayout.COMPACT -> SampleCard(plate, modifier) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    icons.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { icon -> SampleIcon(icon, glyph, accent, cell * 0.78f) }
                        }
                    }
                }
            }

            MenuLayout.DOCK -> SampleCard(plate, modifier, wide = true) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    icons.take(4).chunked(4).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            row.forEach { icon -> SampleIcon(icon, glyph, accent, cell * 0.86f) }
                        }
                    }
                    icons.drop(4).chunked(4).forEach { row ->
                        if (row.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            row.forEach { icon -> SampleIcon(icon, glyph, accent, cell * 0.86f) }
                        }
                    }
                }
            }

            MenuLayout.COLUMN -> SampleCard(plate, modifier) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    icons.take(4).forEach { icon ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .width(112.dp)
                                .height(30.dp)
                                .clip(CircleShape)
                                .background(glyph.copy(alpha = 0.10f)),
                        ) {
                            SampleIcon(icon, glyph, accent, 20.dp, plain = true)
                        }
                    }
                }
            }

            MenuLayout.HONEYCOMB -> SampleCard(plate, modifier) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val rows = listOf(3, 2)
                    var index = 0
                    rows.forEach { count ->
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            repeat(count) {
                                val icon = icons[index % icons.size]
                                index++
                                SampleIcon(icon, glyph, accent, cell * 0.78f)
                            }
                        }
                    }
                }
            }

            MenuLayout.STRIP -> SampleCard(plate, modifier, wide = true) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    icons.forEach { icon -> SampleIcon(icon, glyph, accent, cell * 0.72f) }
                }
            }
        }
    }
}

@Composable
private fun SampleCard(
    plate: Color,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = if (wide) 2.dp else 24.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(plate)
            .padding(10.dp),
        content = content,
    )
}

@Composable
private fun SampleIcon(
    icon: Int,
    glyph: Color,
    accent: Color,
    size: Dp,
    modifier: Modifier = Modifier,
    plain: Boolean = false,
    strong: Boolean = false,
) {
    val res = icon
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.32f))
            .background(
                when {
                    strong -> accent.copy(alpha = 0.9f)
                    plain -> Color.Transparent
                    else -> glyph.copy(alpha = 0.12f)
                }
            ),
    ) {
        Icon(
            painter = painterResource(res),
            contentDescription = null,
            tint = if (strong) Color.White else accent,
            modifier = Modifier.size(size * 0.54f),
        )
    }
}

// --- page 3: Edge panel -------------------------------------------------------

@Composable
private fun EdgePage(prefs: Prefs, onUpdate: (Prefs) -> Unit, onOpenPanel: () -> Unit, accent: Color) {
    PageLayout(
        accent = accent,
        hero = {
            Column {
                EdgePreview(
                    prefs = prefs,
                    modifier = Modifier.fillMaxWidth().height(280.dp),
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        if (!prefs.edgeEnabled) onUpdate(prefs.copy(edgeEnabled = true))
                        onOpenPanel()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Swipe, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open the real Edge panel now")
                }
            }
        },
        controls = {
            PageHeading(
                "Opensung Edge",
                "A Samsung-style pull-out panel on either edge. Pick its shape, dedicated theme, position and shortcuts — live.",
                accent,
            )
            GlassCard {
                ToggleRow(
                    title = "Show Edge handle",
                    checked = prefs.edgeEnabled,
                    onChange = { onUpdate(prefs.copy(edgeEnabled = it)) },
                    icon = painterResource(R.drawable.ic_apps),
                    detail = "Optional side handle — tap to open Tools and Apps, drag to move it.",
                )
            }
            Spacer(Modifier.height(10.dp))
            GlassCard {
                Label("Edge shape • ${EdgeShape.entries.size}", accent)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    EdgeShape.entries.forEach { shape ->
                        SelectChip(
                            text = shape.title,
                            selected = shape == prefs.edgeShape,
                            accent = accent,
                            onClick = { onUpdate(prefs.copy(edgeShape = shape)) },
                        )
                    }
                }
                Text(
                    prefs.edgeShape.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            GlassCard {
                Label("Edge theme • ${EdgeTheme.entries.size}", accent)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    EdgeTheme.entries.forEach { theme ->
                        val selected = theme == prefs.edgeTheme
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onUpdate(prefs.copy(edgeTheme = theme)) }
                                .padding(4.dp),
                        ) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .border(
                                        width = if (selected) 2.dp else 0.dp,
                                        color = if (selected) accent else Color.Transparent,
                                        shape = RoundedCornerShape(16.dp),
                                    )
                                    .padding(2.dp)
                            ) {
                                EdgeThemeSwatch(theme, size = 42)
                            }
                            Text(
                                theme.title,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.width(58.dp),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            GlassCard {
                Label("Placement", accent)
                val sides = listOf("right" to "Right edge", "left" to "Left edge")
                SegmentedOptions(
                    options = sides.map { it.second },
                    selectedIndex = if (prefs.edgeSide == "left") 1 else 0,
                    onSelect = { onUpdate(prefs.copy(edgeSide = sides[it].first)) },
                )
                Spacer(Modifier.height(8.dp))
                OnboardSlider(
                    label = "Vertical position",
                    value = prefs.edgeYFraction,
                    range = 0.05f..0.95f,
                    valueText = "${(prefs.edgeYFraction * 100).roundToInt()}%",
                    onChange = { onUpdate(prefs.copy(edgeYFraction = it)) },
                )
                OnboardSlider(
                    label = "Handle height",
                    value = prefs.edgeHandleDp,
                    range = 44f..84f,
                    valueText = "${prefs.edgeHandleDp.roundToInt()} dp",
                    onChange = { onUpdate(prefs.copy(edgeHandleDp = it)) },
                )
                ToggleRow(
                    title = "Haptic tick",
                    checked = prefs.edgeHaptic,
                    onChange = { onUpdate(prefs.copy(edgeHaptic = it)) },
                    icon = painterResource(R.drawable.ic_touch),
                    detail = "Light vibration when grabbing the handle or opening the panel.",
                )
            }
        },
    )
}

@Composable
private fun OnboardSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(horizontal = 18.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

// --- page 4: appearance -------------------------------------------------------

@Composable
private fun AppearancePage(prefs: Prefs, onUpdate: (Prefs) -> Unit, accent: Color) {
    val modes = ThemeMode.entries
    PageLayout(
        accent = accent,
        hero = { ThemePreviewCard(prefs) },
        controls = {
            PageHeading(
                "Colours & appearance",
                "Tint the whole app from your favourite menu palette and preview the floating button and menu together.",
                accent,
            )
            GlassCard {
                Label("App theme", accent)
                SegmentedOptions(
                    options = modes.map { it.title },
                    selectedIndex = modes.indexOf(prefs.themeMode).coerceAtLeast(0),
                    onSelect = { onUpdate(prefs.copy(themeMode = modes[it])) },
                )
                ToggleRow(
                    title = "Use colour theme in app",
                    checked = prefs.appColorTheme,
                    onChange = { onUpdate(prefs.copy(appColorTheme = it)) },
                    icon = painterResource(R.drawable.ic_brush),
                    detail = "Tints the whole manager from ${prefs.menuLook.title}. Off uses wallpaper Material You colours.",
                )
            }
            Spacer(Modifier.height(10.dp))
            GlassCard {
                Label("Menu colour theme • ${MenuLook.entries.size}", accent)
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    MenuLook.entries.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { look ->
                                val selected = look == prefs.menuLook
                                Surface(
                                    onClick = { onUpdate(prefs.copy(menuLook = look)) },
                                    shape = RoundedCornerShape(18.dp),
                                    color = if (selected) accent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f),
                                    border = BorderStroke(
                                        width = if (selected) 1.5.dp else 0.dp,
                                        color = if (selected) accent else Color.Transparent,
                                    ),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                                    ) {
                                        ColorThemeSwatch(look, size = 36)
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            look.title,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun ThemePreviewCard(prefs: Prefs) {
    val look = prefs.menuLook
    val plate = Color(look.plate.toInt())
    val glyph = Color(look.glyph.toInt())
    val lookAccent = Color(look.accent.toInt())
    val transition = rememberInfiniteTransition(label = "theme-preview")
    val glow by transition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(1700, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "glow",
    )
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth().height(270.dp),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF1A1730),
                            lerp(Color(0xFF1A1730), lookAccent, 0.45f),
                            lerp(lookAccent, Color(0xFFE45FA8), 0.35f),
                        )
                    )
                )
                .padding(18.dp)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.align(Alignment.CenterStart)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.graphicsLayer {
                            scaleX = glow
                            scaleY = glow
                        }
                    ) {
                        ButtonThemeSwatch(theme = prefs.buttonTheme, size = 56, halo = prefs.iconGlow)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "Floating button",
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            prefs.buttonTheme.title,
                            color = Color.White.copy(alpha = 0.7f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = plate,
                    border = BorderStroke(1.dp, glyph.copy(alpha = 0.14f)),
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Menu preview",
                                color = glyph,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                look.title,
                                color = lookAccent,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(R.drawable.ic_screenshot, R.drawable.ic_pen, R.drawable.ic_touch, R.drawable.ic_aircommand).forEachIndexed { i, icon ->
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (i == 0) lookAccent.copy(alpha = 0.88f) else glyph.copy(alpha = 0.10f))
                                ) {
                                    Icon(
                                        painterResource(icon),
                                        contentDescription = null,
                                        tint = if (i == 0) Color.White else glyph,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                Text(
                    "${look.title} • ${prefs.buttonTheme.title} • ${prefs.menuLayout.title}",
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// --- page 5: Opensung Notes ---------------------------------------------------

@Composable
private fun NotesPage(
    prefs: Prefs,
    notesInstalled: Boolean,
    notesVersion: String?,
    onUpdate: (Prefs) -> Unit,
    onOpenNotes: () -> Unit,
    accent: Color,
) {
    PageLayout(
        accent = accent,
        hero = { NotesHero(notesInstalled, accent) },
        controls = {
            PageHeading(
                "Opensung Notes",
                "Opensung Notes is the handwriting companion. The manager hands pages straight into it — from Quick Note, Smart Select, Screen Write, the Edge panel, pen menu and Air Command.",
                accent,
            )
            GlassCard {
                ToggleRow(
                    title = "Quick Note opens Opensung Notes",
                    checked = prefs.quickNoteInNotes && notesInstalled,
                    onChange = { onUpdate(prefs.copy(quickNoteInNotes = it)) },
                    icon = painterResource(R.drawable.ic_pen),
                    detail = if (notesInstalled) "Quick Note creates a fresh note in Opensung Notes; turn off to use the built-in pen page."
                    else "Opensung Notes is not installed; Quick Note uses the built-in pen page.",
                    enabled = notesInstalled,
                )
                InfoRow(
                    "Notes app",
                    if (notesInstalled) "Installed${notesVersion?.let { " v$it" }.orEmpty()} — hand-off ready"
                    else "Not installed — built-in page used",
                )
                NavRow(
                    title = if (notesInstalled) "Open Opensung Notes" else "Get Opensung Notes",
                    detail = if (notesInstalled) "Open the notes app on your library, or create a new note from any Opensung tool."
                    else "Download Opensung Notes from GitHub to unlock note hand-off.",
                    icon = painterResource(R.drawable.ic_pen),
                    trailing = if (notesInstalled) "Open" else "Get",
                    onClick = onOpenNotes,
                )
            }
            Spacer(Modifier.height(10.dp))
            GlassCard {
                Label("Every hand-off", accent)
                WelcomeRow(R.drawable.ic_touch, "Smart Select → Notes", "Crop a region and tap Notes to save it as a new note with a timestamped title.")
                WelcomeRow(R.drawable.ic_pen, "Screen Write → Notes", "Write or highlight over a screenshot, then save the page straight into Notes.")
                WelcomeRow(R.drawable.ic_pen, "Quick Note & Edge → New note", "Quick Note, the Edge panel and the pen menu can open a blank note or the Notes app itself.")
                WelcomeRow(R.drawable.ic_aircommand, "Air Command → Open Notes", "Jump into Opensung Notes without leaving the pen workflow.")
            }
        },
    )
}

@Composable
private fun NotesHero(notesInstalled: Boolean, accent: Color) {
    val transition = rememberInfiniteTransition(label = "notes")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "sweep",
    )
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = Color(0xFF14182C),
        modifier = Modifier.fillMaxWidth().height(270.dp),
    ) {
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF14182C), Color(0xFF2A2148), lerp(Color(0xFF2A2148), accent, 0.45f))))) {
            // Note page.
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 22.dp, end = 110.dp, top = 22.dp, bottom = 22.dp)
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFFFBF8F1))
                    .padding(14.dp)
            ) {
                Column {
                    Text(
                        "Quick note",
                        color = Color(0xFF22304A),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(8.dp))
                    Canvas(Modifier.fillMaxWidth().height(70.dp)) {
                        val pts = listOf(
                            Offset(0f, size.height * 0.55f),
                            Offset(size.width * 0.18f, size.height * 0.25f),
                            Offset(size.width * 0.36f, size.height * 0.62f),
                            Offset(size.width * 0.55f, size.height * 0.30f),
                            Offset(size.width * 0.78f, size.height * 0.68f),
                            Offset(size.width * 0.96f, size.height * 0.36f),
                        )
                        for (i in 0 until pts.size - 1) {
                            drawLine(accent, pts[i], pts[i + 1], strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    repeat(3) { i ->
                        Box(
                            Modifier
                                .fillMaxWidth(if (i == 2) 0.6f else 0.9f)
                                .height(7.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFCBD5E1).copy(alpha = 0.65f))
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (notesInstalled) Color(0xFF22A06B) else Color(0xFFE07A3F))
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (notesInstalled) "Saved to Opensung Notes" else "Notes not installed",
                            color = Color(0xFF33506E),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
            // Floating hand-off chip animating over the page.
            Surface(
                shape = CircleShape,
                color = accent.copy(alpha = 0.92f),
                shadowElevation = 10.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 38.dp, end = 18.dp)
                    .graphicsLayer {
                        translationY = sweep * 12f
                        alpha = 0.82f + 0.18f * sweep
                    }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_pen), contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (notesInstalled) "Hand-off ready" else "Get Notes",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.12f),
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 24.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_touch), contentDescription = null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Smart Select / Screen Write", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

// --- page 6: done -------------------------------------------------------------

@Composable
private fun DonePage(prefs: Prefs, palmEnabled: Boolean, notesInstalled: Boolean, accent: Color) {
    PageLayout(
        accent = accent,
        hero = { DoneHero(accent) },
        controls = {
            PageHeading(
                "You're all set",
                "Everything is saved already — you can change any of it later in Opensung Manager, and replay this setup from Advanced → Setup.",
                accent,
            )
            GlassCard {
                SummaryRow("Palm rejection", if (palmEnabled) "Active" else "Off")
                SummaryRow("Floating button", "${prefs.buttonTheme.title} • halo ${if (prefs.iconGlow) "on" else "off"}")
                SummaryRow("Menu", "${prefs.menuLayout.title} • ${prefs.menuAnimation.title} • ${prefs.menuLook.title}")
                SummaryRow("Menu palette", prefs.menuLook.title)
                SummaryRow("Edge", if (prefs.edgeEnabled) "${prefs.edgeShape.title} • ${prefs.edgeTheme.title} • ${prefs.edgeSide} edge" else "Off")
                SummaryRow("Opensung Notes", if (notesInstalled) "Connected" else "Not installed (optional)")
                SummaryRow("App theme", prefs.themeMode.title + if (prefs.appColorTheme) " • menu-tinted" else "")
            }
            Spacer(Modifier.height(10.dp))
            Note("Tip: tap the Edge handle on the side of the screen any time, or use the Open Edge panel button in the Edge tab. The gear inside the panel brings you straight back here.")
        },
    )
}

@Composable
private fun DoneHero(accent: Color) {
    val transition = rememberInfiniteTransition(label = "done")
    val burst by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "burst",
    )
    val check = remember { Animatable(0f) }
    LaunchedEffect(Unit) { check.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 180f)) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxWidth().height(300.dp)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            repeat(18) { i ->
                val angle = (i * 20f + burst * 160f) * PI.toFloat() / 180f
                val dist = size.minDimension * (0.14f + 0.30f * burst)
                val alpha = (1f - burst).coerceIn(0f, 1f) * 0.8f
                drawCircle(
                    color = accent.copy(alpha = alpha),
                    radius = (3f + (i % 3)) * density,
                    center = Offset(c.x + dist * cos(angle), c.y + dist * sin(angle)),
                )
            }
            drawCircle(accent.copy(alpha = 0.14f), size.minDimension * 0.32f, c)
            drawCircle(accent.copy(alpha = 0.22f), size.minDimension * 0.26f, c)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(110.dp)
                .graphicsLayer {
                    val v = check.value
                    scaleX = 0.4f + 0.6f * v
                    scaleY = 0.4f + 0.6f * v
                    alpha = v.coerceIn(0f, 1f)
                }
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(accent, Color(0xFF22A06B))))
        ) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(58.dp),
            )
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(120.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun layoutDetailForOnboarding(layout: MenuLayout): String = when (layout) {
    MenuLayout.LIST -> "A classic card: icon and name in a clean vertical list."
    MenuLayout.RADIAL -> "Floating bubbles all the way around the pen button."
    MenuLayout.GRID -> "Two-column card of big icon cells and no names."
    MenuLayout.STRIP -> "One shortest-possible row of icons."
    MenuLayout.FAN -> "Half-ring of bubbles opening towards the middle of the screen."
    MenuLayout.CARDS -> "Two-column named tiles — icon over name, great with 4–6 shortcuts."
    MenuLayout.COLUMN -> "One vertical column of wide icon buttons."
    MenuLayout.HONEYCOMB -> "Staggered 3-2-3 grid of round cells."
    MenuLayout.COMPACT -> "Dense three-column icon grid that keeps the card small."
    MenuLayout.DOCK -> "Wide four-column icon dock that spreads across the screen."
    MenuLayout.PILLS -> "Separate rounded pill rows with icon and name."
    MenuLayout.ARC -> "Rainbow arc of bubbles arching over the pen button."
}
