package app.repulse.mobile.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.ai.AiContext
import app.repulse.core.ai.AiMessage
import app.repulse.core.ai.AiProvider
import app.repulse.mobile.AiAssistant
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val BUBBLE = 58.dp
private val AI_GRADIENT = listOf(Color(0xFF7B61FF), Color(0xFF2FB8FF))

/** What the screen behind the chat is, in words the AI understands. */
internal fun aiScreenFor(route: String): String = when {
    route == Routes.HOME -> "Summary tab"
    route == Routes.WORKOUT_CHOICES -> "Workout tab (choosing a workout)"
    route == Routes.PR3000 -> "Bowflex PR3000 workouts"
    route == Routes.WORKOUT -> "Live workout in progress"
    route == Routes.PROGRESS -> "Progress tab"
    route == Routes.HISTORY -> "Workout history"
    route.startsWith("session/") -> "Details of one finished workout"
    route == Routes.EQUIPMENT -> "Power Rod equipment"
    route == Routes.ROUTINES || route.startsWith("routine/") -> "Routines"
    route == Routes.CATALOG -> "Exercise catalog"
    route == Routes.HEALTH -> "Health Connect settings"
    route == Routes.NUTRIJOURNAL -> "NutriJournal settings"
    route == Routes.BACKUP -> "Backup settings"
    route == Routes.PHONE_SYNC -> "Phone sync settings (Android ↔ iPhone)"
    else -> "REPULSE"
}

private fun suggestionsFor(route: String): List<String> = when {
    route.startsWith("session/") -> listOf("How did this workout go?", "What should I change next time?", "Compare it with my last similar workout")
    route == Routes.WORKOUT -> listOf("What load should I use for my next set?", "How long should I rest?", "What should I do after this?")
    route == Routes.PROGRESS || route == Routes.HISTORY -> listOf("Am I getting stronger?", "Which muscles am I neglecting?", "Review my last month")
    route == Routes.WORKOUT_CHOICES || route == Routes.PR3000 -> listOf("Plan my workout for today", "What should I train today?", "How do I pick body-area exercises?")
    else -> listOf("Review my week", "Plan my next workout", "What should I eat to recover?", "How do I set my Power Rods?")
}

/**
 * The AI coach, floating over every screen: a button you can drag anywhere, and a chat window that
 * grows out of it when tapped. Drag the window by its top bar to move it; tap the button or the
 * close icon to shrink it back into the button. The app behind stays usable.
 */
@Composable
internal fun AiBubble(route: String) {
    val ai = LocalContainer.current.ai
    var open by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(route) {
        ai.screen.value = aiScreenFor(route)
        ai.screenSession.value = route.takeIf { it.startsWith("session/") }?.removePrefix("session/")?.let { app.repulse.core.model.SessionId(it) }
    }
    BackHandler(enabled = open) { open = false }
    val prefs = LocalContext.current.getSharedPreferences("ai_assistant", android.content.Context.MODE_PRIVATE)
    // Positions are fractions of the free space, so they survive rotation and the keyboard.
    var bx by remember { mutableFloatStateOf(prefs.getFloat("bubbleX", 1f)) }
    var by by remember { mutableFloatStateOf(prefs.getFloat("bubbleY", 0.78f)) }
    var wx by remember { mutableFloatStateOf(prefs.getFloat("windowX", -1f)) }
    var wy by remember { mutableFloatStateOf(prefs.getFloat("windowY", -1f)) }
    val busy by ai.busy.collectAsStateWithLifecycle()

    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        val d = LocalDensity.current
        val edge = with(d) { 12.dp.toPx() }
        val w = with(d) { maxWidth.toPx() }
        val h = with(d) { maxHeight.toPx() }
        val bubble = with(d) { BUBBLE.toPx() }
        val bubbleRangeX = (w - bubble - 2 * edge).coerceAtLeast(1f)
        val bubbleRangeY = (h - bubble - 2 * edge).coerceAtLeast(1f)
        val bubbleLeft = edge + bx * bubbleRangeX
        val bubbleTop = edge + by * bubbleRangeY

        // A compact window (up to 380dp × 540dp) that leaves room to move it; always fully on screen, also above the keyboard.
        val winW = minOf(w * 0.9f, with(d) { 380.dp.toPx() })
        // It opens on the side of the button with more room (above or below), sized to fit there.
        val spaceAbove = bubbleTop - 2 * edge
        val spaceBelow = h - (bubbleTop + bubble) - 2 * edge
        val above = spaceAbove >= spaceBelow
        val wanted = minOf(with(d) { 540.dp.toPx() }, h * 0.6f)
        val winH = minOf(h - 2 * edge, maxOf(minOf(wanted, if (above) spaceAbove else spaceBelow), with(d) { 300.dp.toPx() }))
        val winRangeX = (w - winW - 2 * edge).coerceAtLeast(0f)
        val winRangeY = (h - winH - 2 * edge).coerceAtLeast(0f)
        // Until you move it, the window opens next to the button, lined up with its side.
        val anchoredLeft = if (bx > 0.5f) bubbleLeft + bubble - winW else bubbleLeft
        val anchoredTop = if (above) bubbleTop - winH - edge else bubbleTop + bubble + edge
        val winLeft = if (wx >= 0f) edge + wx * winRangeX else anchoredLeft.coerceIn(edge, edge + winRangeX)
        val winTop = if (wy >= 0f) edge + wy * winRangeY else anchoredTop.coerceIn(edge, edge + winRangeY)
        // Grow from (and shrink back into) the centre of the button.
        val origin = TransformOrigin((bubbleLeft + bubble / 2 - winLeft) / winW, (bubbleTop + bubble / 2 - winTop) / winH)

        AnimatedVisibility(
            visible = open,
            modifier = Modifier.offset { IntOffset(winLeft.roundToInt(), winTop.roundToInt()) },
            enter = scaleIn(spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.05f, transformOrigin = origin) + fadeIn(tween(160)),
            exit = scaleOut(tween(220), targetScale = 0.05f, transformOrigin = origin) + fadeOut(tween(200)),
        ) {
            AiWindow(
                route = route,
                width = with(d) { winW.toDp() },
                height = with(d) { winH.toDp() },
                onClose = { open = false },
                onMove = { dx, dy ->
                    wx = ((winLeft + dx - edge) / winRangeX.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    wy = ((winTop + dy - edge) / winRangeY.coerceAtLeast(1f)).coerceIn(0f, 1f)
                },
                onMoved = { prefs.edit().putFloat("windowX", wx).putFloat("windowY", wy).apply() },
            )
        }

        // The button sits above the window, so you can always tap it to close the chat.
        val turn by animateFloatAsState(if (open) 1f else 0f, spring(dampingRatio = 0.6f), label = "aiTurn")
        Box(
            Modifier
                .offset { IntOffset(bubbleLeft.roundToInt(), bubbleTop.roundToInt()) }
                .size(BUBBLE)
                .shadow(14.dp, CircleShape)
                .clip(CircleShape)
                .background(Brush.linearGradient(AI_GRADIENT))
                .pointerInput(bubbleRangeX, bubbleRangeY) {
                    detectDragGestures(
                        onDragEnd = {
                            bx = if (bx < 0.5f) 0f else 1f // snap to the nearer side
                            prefs.edit().putFloat("bubbleX", bx).putFloat("bubbleY", by).apply()
                        },
                    ) { change, drag ->
                        change.consume()
                        bx = (bx + drag.x / bubbleRangeX).coerceIn(0f, 1f)
                        by = (by + drag.y / bubbleRangeY).coerceIn(0f, 1f)
                    }
                }
                .pressable { open = !open }
                .semantics { contentDescription = if (open) "Close the AI coach" else "Ask the AI coach" },
            contentAlignment = Alignment.Center,
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(BUBBLE - 8.dp), color = Color.White, strokeWidth = 2.dp)
            // The sparkle turns into a close cross while the chat is open.
            if (turn > 0.5f) GlyphIcon(Glyph.PLUS, Color.White, 26.dp, Modifier.rotate(45f * turn))
            else GlyphIcon(Glyph.SPARKLE, Color.White, 28.dp, Modifier.rotate(90f * turn))
        }
    }
}

/** The floating chat window. Its top bar is the handle you drag it by. */
@Composable
private fun AiWindow(route: String, width: Dp, height: Dp, onClose: () -> Unit, onMove: (Float, Float) -> Unit, onMoved: () -> Unit) {
    val ai = LocalContainer.current.ai
    val settings by ai.settings.collectAsStateWithLifecycle()
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(28.dp)
    // The drag handler lives across recompositions; always call the latest position callbacks.
    val move by rememberUpdatedState(onMove)
    val moved by rememberUpdatedState(onMoved)
    Column(
        Modifier
            .size(width, height)
            .shadow(24.dp, shape)
            .clip(shape)
            .background(scheme.surfaceContainer)
            .border(BorderStroke(1.dp, Brush.linearGradient(AI_GRADIENT.map { it.copy(alpha = 0.55f) })), shape),
    ) {
        // Drag handle + title bar.
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(AI_GRADIENT[0].copy(alpha = 0.22f), Color.Transparent)))
                .pointerInput(Unit) {
                    detectDragGestures(onDragEnd = { moved() }) { change, drag -> change.consume(); move(drag.x, drag.y) }
                }
                .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 4.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).clip(CircleShape).background(scheme.onSurfaceVariant.copy(alpha = 0.4f)))
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(Glyph.SPARKLE, scheme.primary, 20.dp)
                Spacer(Modifier.size(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("AI coach", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (settings.hasKey && !showSettings) Text(settings.model, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1)
                }
                if (settings.hasKey && !showSettings) AiMenu(ai, onSettings = { showSettings = true })
                TextButton(onClick = onClose) { Text("✕", style = MaterialTheme.typography.titleMedium) }
            }
            // Both connected? Switch between them right here.
            if (settings.connected.size > 1 && !showSettings) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AiProvider.entries.filter { it in settings.connected }.forEach { p -> FilterChip(selected = settings.provider == p, onClick = { ai.use(p) }, label = { Text(p.title) }) }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp)) {
            if (!settings.hasKey || showSettings) AiSettingsPane(ai, settings, onDone = { showSettings = false })
            else AiConversation(ai, route)
        }
    }
}

@Composable
private fun AiMenu(ai: AiAssistant, onSettings: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Box {
        TextButton(onClick = { menu = true }) { Text("More") }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("New chat") }, onClick = { menu = false; ai.resetChat() })
            DropdownMenuItem(
                text = { Text("Send my summary to ChatGPT or Gemini app") },
                onClick = {
                    menu = false
                    scope.launch {
                        val text = "I use the REPULSE workout app. Here is my latest training. Coach me: what went well, what to improve, and my next workout.\n\n" + AiContext.summary(ai.snapshot())
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Send to"))
                    }
                },
            )
            DropdownMenuItem(text = { Text("AI settings") }, onClick = { menu = false; onSettings() })
        }
    }
}

@Composable
private fun ColumnScope.AiConversation(ai: AiAssistant, route: String) {
    val messages by ai.messages.collectAsStateWithLifecycle()
    val busy by ai.busy.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    LaunchedEffect(messages.size, busy) { if (messages.isNotEmpty()) list.animateScrollToItem(messages.size - 1 + if (busy) 1 else 0) }
    fun send() { if (!busy && input.isNotBlank()) { ai.ask(input); input = "" } }

    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (messages.isEmpty()) item {
            Text(
                "Ask about your training, recovery or how REPULSE works. Your latest workouts are included automatically.",
                Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        itemsIndexed(messages) { _, m -> MessageBubble(m, Modifier.animateItem()) }
        if (busy) item {
            Row(Modifier.animateItem(), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(8.dp))
                Text("Thinking…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (messages.isEmpty() && !busy) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            suggestionsFor(route).forEach { q -> AssistChip(onClick = { ai.ask(q) }, label = { Text(q) }) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f),
            placeholder = { Text("Ask anything…") }, maxLines = 4, shape = RoundedCornerShape(20.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
        )
        Spacer(Modifier.size(6.dp))
        val ready = !busy && input.isNotBlank()
        Box(
            Modifier.size(48.dp).clip(CircleShape)
                .background(if (ready) Brush.linearGradient(AI_GRADIENT) else Brush.linearGradient(listOf(Color.Gray.copy(alpha = 0.3f), Color.Gray.copy(alpha = 0.3f))))
                .pressable(enabled = ready) { send() }
                .semantics { contentDescription = "Send" },
            contentAlignment = Alignment.Center,
        ) { GlyphIcon(Glyph.CHEVRON_UP, Color.White, 24.dp) }
    }
}

@Composable
private fun MessageBubble(m: AiMessage, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth(), contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
        val bg = when {
            m.isError -> scheme.errorContainer
            m.fromUser -> scheme.primaryContainer
            else -> scheme.surfaceContainerHighest
        }
        SelectionContainer {
            Text(
                markdown(m.text),
                Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(18.dp)).background(bg).padding(horizontal = 12.dp, vertical = 9.dp),
                color = if (m.isError) scheme.onErrorContainer else if (m.fromUser) scheme.onPrimaryContainer else scheme.onSurface,
            )
        }
    }
}

/** Just enough Markdown for chat replies: **bold**, headings and bullet lists. */
internal fun markdown(text: String): AnnotatedString = buildAnnotatedString {
    text.lines().forEachIndexed { i, raw ->
        if (i > 0) append('\n')
        var line = raw
        val heading = line.trimStart().startsWith("#")
        if (heading) line = line.trimStart().trimStart('#').trim()
        val bullet = Regex("""^(\s*)[*-]\s+""").find(line)
        if (bullet != null) line = bullet.groupValues[1] + "• " + line.substring(bullet.range.last + 1)
        line.split("**").forEachIndexed { j, part ->
            if (heading || j % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) } else append(part)
        }
    }
}

@Composable
private fun ColumnScope.AiSettingsPane(ai: AiAssistant, settings: AiAssistant.Settings, onDone: () -> Unit) {
    var provider by rememberSaveable { mutableStateOf(settings.provider) }
    var key by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var modelMenu by remember { mutableStateOf(false) }
    var goal by rememberSaveable { mutableStateOf(settings.goal) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val connected = provider in settings.connected

    LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(
                "Connect Gemini, your ChatGPT Plus/Pro account, or both. REPULSE sends your goal, body weight and workouts with each question, straight from this phone.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
            )
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AiProvider.entries.forEach { p ->
                    FilterChip(
                        selected = provider == p, onClick = { provider = p; error = null; key = "" },
                        label = { Text(p.title + if (p in settings.connected) " ✓" else "") },
                    )
                }
            }
        }
        if (connected) item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (provider.signIn) "Signed in to ChatGPT" + (ai.chatGptEmail()?.let { " as $it" } ?: "") else "${provider.title} is connected",
                    fontWeight = FontWeight.Bold,
                )
                if (provider.signIn) Text("Uses your plan's limits (Plus has a 5-hour limit shared by all apps).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (settings.provider != provider) Button(onClick = { ai.use(provider) }) { Text("Chat with ${provider.title}") }
                Box {
                    OutlinedButton(onClick = { modelMenu = true }) {
                        Text("Model: " + if (settings.provider == provider) settings.model else ai.models(provider).firstOrNull().orEmpty())
                    }
                    DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                        ai.models(provider).forEach { m -> DropdownMenuItem(text = { Text(m) }, onClick = { modelMenu = false; ai.use(provider); ai.setModel(m) }) }
                    }
                }
                TextButton(onClick = { ai.disconnect(provider) }) { Text(if (provider.signIn) "Sign out of ChatGPT" else "Remove ${provider.title} key") }
            }
        } else if (provider.signIn) item {
            val signingIn by ai.signingIn.collectAsStateWithLifecycle()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Use your ChatGPT Plus or Pro plan", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Sign in with your ChatGPT account; no API key or extra billing. It counts against your plan's limits (Plus has a 5-hour limit shared by all apps) and can't see your ChatGPT chats.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(
                    onClick = { error = null; scope.launch { error = ai.signInWithChatGpt() } },
                    enabled = !signingIn,
                ) { Text(if (signingIn) "Finish signing in in your browser…" else "Sign in with ChatGPT") }
            }
        } else item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(provider.keyHint, style = MaterialTheme.typography.labelLarge)
                if (provider == AiProvider.GEMINI) Text("On Gemini's free tier, Google may use your chats to improve its products.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(provider.keyUrl))) }) { Text("Get a key") }
                OutlinedTextField(
                    value = key, onValueChange = { key = it; error = null }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("${provider.title} API key") }, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(
                    onClick = { checking = true; scope.launch { error = ai.connect(provider, key); checking = false; if (error == null) key = "" } },
                    enabled = !checking && key.isNotBlank(),
                ) { Text(if (checking) "Checking…" else "Connect") }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Your goal", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                AiAssistant.GOALS.forEach { g -> FilterChip(selected = goal == g, onClick = { goal = g; ai.setGoal(g) }, label = { Text(g) }) }
                OutlinedTextField(value = goal, onValueChange = { goal = it; ai.setGoal(it) }, modifier = Modifier.fillMaxWidth(), label = { Text("Or describe it") })
            }
        }
        if (settings.hasKey) item { Button(onClick = onDone, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) { Text("Back to chat") } }
    }
}
