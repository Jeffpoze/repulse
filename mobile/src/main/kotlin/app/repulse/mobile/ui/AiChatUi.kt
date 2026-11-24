package app.repulse.mobile.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.ai.AiContext
import app.repulse.core.ai.AiMessage
import app.repulse.core.ai.AiProvider
import app.repulse.mobile.AiAssistant
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val BUBBLE = 56.dp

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
    else -> "REPULSE"
}

private fun suggestionsFor(route: String): List<String> = when {
    route.startsWith("session/") -> listOf("How did this workout go?", "What should I change next time?", "Compare it with my last similar workout")
    route == Routes.WORKOUT -> listOf("What load should I use for my next set?", "How long should I rest?", "What should I do after this?")
    route == Routes.PROGRESS || route == Routes.HISTORY -> listOf("Am I getting stronger?", "Which muscles am I neglecting?", "Review my last month")
    route == Routes.WORKOUT_CHOICES || route == Routes.PR3000 -> listOf("Plan my workout for today", "What should I train today?", "How do I pick body-area exercises?")
    else -> listOf("Review my week", "Plan my next workout", "What should I eat to recover?", "How do I set my Power Rods?")
}

/** The floating AI button, over every screen. Drag it anywhere; tap it to chat. */
@Composable
internal fun AiBubble(route: String) {
    val ai = LocalContainer.current.ai
    var open by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(route) { ai.screen.value = aiScreenFor(route); ai.screenSession.value = route.takeIf { it.startsWith("session/") }?.removePrefix("session/")?.let { app.repulse.core.model.SessionId(it) } }
    val prefs = LocalContext.current.getSharedPreferences("ai_assistant", android.content.Context.MODE_PRIVATE)
    // Position as a fraction of the screen so it survives rotation; default: right side, above the tab bar.
    var fx by remember { mutableFloatStateOf(prefs.getFloat("bubbleX", 1f)) }
    var fy by remember { mutableFloatStateOf(prefs.getFloat("bubbleY", 0.78f)) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val maxX = with(density) { (maxWidth - BUBBLE - 24.dp).toPx() }
        val maxY = with(density) { (maxHeight - BUBBLE - 48.dp).toPx() }
        val margin = with(density) { 12.dp.toPx() }
        val busy by ai.busy.collectAsStateWithLifecycle()
        Box(
            Modifier
                .offset { IntOffset((margin + fx * maxX).roundToInt(), (with(density) { 40.dp.toPx() } + fy * maxY).roundToInt()) }
                .size(BUBBLE)
                .shadow(12.dp, CircleShape)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFF7B61FF), Color(0xFF2FB8FF))))
                .pointerInput(maxX, maxY) {
                    detectDragGestures(
                        onDragEnd = {
                            // Snap to the nearer side, like chat heads.
                            fx = if (fx < 0.5f) 0f else 1f
                            prefs.edit().putFloat("bubbleX", fx).putFloat("bubbleY", fy).apply()
                        },
                    ) { change, drag ->
                        change.consume()
                        fx = (fx + drag.x / maxX).coerceIn(0f, 1f)
                        fy = (fy + drag.y / maxY).coerceIn(0f, 1f)
                    }
                }
                .pressable { open = true }
                .semantics { contentDescription = "Ask the AI coach" },
            contentAlignment = Alignment.Center,
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(BUBBLE - 8.dp), color = Color.White, strokeWidth = 2.dp)
            GlyphIcon(Glyph.SPARKLE, Color.White, 28.dp)
        }
    }
    if (open) AiChatSheet(route) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiChatSheet(route: String, onDismiss: () -> Unit) {
    val ai = LocalContainer.current.ai
    val settings by ai.settings.collectAsStateWithLifecycle()
    var showSettings by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f).imePadding().padding(horizontal = 16.dp)) {
            if (!settings.hasKey || showSettings) AiSettingsPane(ai, settings, onDone = { showSettings = false })
            else AiConversation(ai, settings, route, onSettings = { showSettings = true })
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.AiConversation(ai: AiAssistant, settings: AiAssistant.Settings, route: String, onSettings: () -> Unit) {
    val messages by ai.messages.collectAsStateWithLifecycle()
    val busy by ai.busy.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(messages.size, busy) { if (messages.isNotEmpty()) list.animateScrollToItem(messages.size - 1 + if (busy) 1 else 0) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        GlyphIcon(Glyph.SPARKLE, MaterialTheme.colorScheme.primary, 22.dp)
        Spacer(Modifier.size(8.dp))
        Column(Modifier.weight(1f)) {
            Text("AI coach", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("${settings.provider.title} · ${settings.model}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (messages.isEmpty()) item {
            Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Ask about your training, recovery or how REPULSE works. Your latest workouts are included automatically.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(messages) { MessageBubble(it) }
        if (busy) item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.size(8.dp)); Text("Thinking…", color = MaterialTheme.colorScheme.onSurfaceVariant) } }
    }
    if (messages.isEmpty() && !busy) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            suggestionsFor(route).forEach { q -> AssistChip(onClick = { ai.ask(q) }, label = { Text(q) }) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f),
            placeholder = { Text("Ask anything…") }, maxLines = 5,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { if (!busy) { ai.ask(input); input = "" } }),
        )
        Spacer(Modifier.size(8.dp))
        Button(onClick = { ai.ask(input); input = "" }, enabled = !busy && input.isNotBlank()) { Text("Send") }
    }
}

@Composable
private fun MessageBubble(m: AiMessage) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
        val bg = when {
            m.isError -> scheme.errorContainer
            m.fromUser -> scheme.primaryContainer
            else -> scheme.surfaceContainerHigh
        }
        SelectionContainer {
            Text(
                markdown(m.text),
                Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(18.dp)).background(bg).padding(horizontal = 14.dp, vertical = 10.dp),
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
        val parts = line.split("**")
        parts.forEachIndexed { j, part ->
            if (heading || j % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) } else append(part)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.AiSettingsPane(ai: AiAssistant, settings: AiAssistant.Settings, onDone: () -> Unit) {
    var provider by rememberSaveable { mutableStateOf(settings.provider) }
    var key by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var modelMenu by remember { mutableStateOf(false) }
    var goal by rememberSaveable { mutableStateOf(settings.goal) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("AI coach settings", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "Chat with Gemini or ChatGPT about your training. REPULSE sends your goal, body weight and workouts with each question, straight from this phone to the AI you choose using your own API key.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AiProvider.entries.forEach { p -> FilterChip(selected = provider == p, onClick = { provider = p; error = null }, label = { Text(p.title) }) }
            }
        }
        if (settings.hasKey && provider == settings.provider) item {
            Text("Connected to ${settings.provider.title}", fontWeight = FontWeight.Bold)
            Box {
                OutlinedButton(onClick = { modelMenu = true }) { Text("Model: ${settings.model}") }
                DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                    ai.models().forEach { m -> DropdownMenuItem(text = { Text(m) }, onClick = { modelMenu = false; ai.setModel(m) }) }
                }
            }
            TextButton(onClick = { ai.disconnect() }) { Text("Remove key") }
        } else item {
            Text(provider.keyHint, style = MaterialTheme.typography.labelLarge)
            if (provider == AiProvider.GEMINI) Text("On Gemini's free tier, Google may use your chats to improve its products.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(provider.keyUrl))) }) { Text("Get a key") }
            OutlinedTextField(
                value = key, onValueChange = { key = it; error = null }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("API key") }, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = { checking = true; scope.launch { error = ai.connect(provider, key); checking = false; if (error == null) { key = ""; onDone() } } },
                enabled = !checking && key.isNotBlank(),
            ) { Text(if (checking) "Checking…" else "Connect") }
        }
        item {
            Text("Your goal", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            AiAssistant.GOALS.forEach { g -> FilterChip(selected = goal == g, onClick = { goal = g; ai.setGoal(g) }, label = { Text(g) }) }
            OutlinedTextField(value = goal, onValueChange = { goal = it; ai.setGoal(it) }, modifier = Modifier.fillMaxWidth(), label = { Text("Or describe it") })
        }
        if (settings.hasKey) item { Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Back to chat") } }
    }
}
