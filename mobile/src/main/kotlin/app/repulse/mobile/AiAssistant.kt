package app.repulse.mobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Log
import app.repulse.core.ai.AiChat
import app.repulse.core.ai.ChatGptAuth
import app.repulse.core.ai.ChatGptConnection
import app.repulse.core.ai.AiHttpRequest
import app.repulse.core.ai.AiMessage
import app.repulse.core.ai.AiModels
import app.repulse.core.ai.AiProvider
import app.repulse.core.ai.AiSnapshot
import app.repulse.core.ai.AiStep
import app.repulse.core.ai.AiWorkout
import app.repulse.core.model.SessionId
import app.repulse.core.workout.personalBests
import app.repulse.mobile.ui.caloriesFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URL
import java.security.KeyStore
import java.time.Instant
import java.time.ZoneId
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The AI coach behind the floating button: your settings, your API key (encrypted with a key only
 * this phone's keystore holds), and the conversation. The conversation logic is shared with the
 * iPhone app (core/ai); this class sends the requests and gathers your data for each question.
 */
internal class AiAssistant(private val context: Context, private val container: AppContainer) {
    private val prefs = context.getSharedPreferences("ai_assistant", Context.MODE_PRIVATE)
    private fun keyFile(p: AiProvider) = AtomicFile(File(context.noBackupFilesDir, "ai-key-${p.name}.bin"))

    /**
     * [provider] is the one the chat uses now; [connected] are all with a saved key, so you can keep
     * both Gemini and ChatGPT connected and switch between them.
     */
    data class Settings(val provider: AiProvider, val model: String, val goal: String, val connected: Set<AiProvider>) {
        val hasKey: Boolean get() = provider in connected
    }

    init {
        // The OpenAI API-key option was replaced by Sign in with ChatGPT: forget any saved key.
        File(context.noBackupFilesDir, "ai-key-OPENAI.bin").delete()
        prefs.edit().remove("model.OPENAI").remove("models.OPENAI").apply()
        // Version 0.5.0 kept one key in ai-key.bin; it belongs to the provider chosen then.
        val old = AtomicFile(File(context.noBackupFilesDir, "ai-key.bin"))
        if (old.baseFile.exists()) {
            // A key saved for the old OpenAI option is dropped, never filed under Gemini.
            val p = AiProvider.named(prefs.getString("provider", null)).takeIf { prefs.getString("provider", null) != "OPENAI" }
                ?: if (prefs.getString("provider", null) == null) AiProvider.GEMINI else null
            if (p != null && !keyFile(p).baseFile.exists()) old.baseFile.renameTo(keyFile(p).baseFile) else old.delete()
            if (p != null) prefs.getString("model", null)?.let { prefs.edit().putString("model.${p.name}", it).putString("models.${p.name}", prefs.getString("models", "")).remove("model").remove("models").apply() }
        }
    }

    private val _settings = MutableStateFlow(readSettings())
    val settings = _settings.asStateFlow()
    private val _messages = MutableStateFlow<List<AiMessage>>(emptyList())
    val messages = _messages.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    /** What the screen behind the chat shows, so "this workout" means something. */
    val screen = MutableStateFlow<String?>(null)
    /** The workout open behind the chat, if any. */
    val screenSession = MutableStateFlow<SessionId?>(null)

    private var chat: AiChat? = null
    private var job: Job? = null

    private fun readSettings(): Settings {
        val provider = (AiProvider.named(prefs.getString("provider", null)) ?: AiProvider.GEMINI)
        return Settings(
            provider = provider,
            model = prefs.getString("model.${provider.name}", null).orEmpty(),
            goal = prefs.getString("goal", null) ?: GOALS.first(),
            connected = AiProvider.entries.filter { keyFile(it).baseFile.exists() }.toSet(),
        )
    }

    /** Switches the chat to [p] (already connected); starts a new conversation. */
    fun use(p: AiProvider) {
        if (p == settings.value.provider) return
        prefs.edit().putString("provider", p.name).apply()
        _settings.value = readSettings()
        resetChat()
    }

    fun setGoal(goal: String) {
        prefs.edit().putString("goal", goal.trim().ifEmpty { GOALS.first() }).apply()
        _settings.value = readSettings()
    }

    fun setModel(model: String) {
        prefs.edit().putString("model.${settings.value.provider.name}", model).apply()
        _settings.value = readSettings()
        resetChat()
    }

    // ---- Sign in with ChatGPT (uses your Plus/Pro plan) ----

    private val _signingIn = MutableStateFlow(false)
    /** True while the browser sign-in is open. */
    val signingIn = _signingIn.asStateFlow()
    private val refreshLock = Mutex()

    /** The signed-in ChatGPT account's email, for settings. */
    fun chatGptEmail(): String? = ChatGptConnection.fromJson(loadKey(AiProvider.CHATGPT_PLAN))?.email

    /**
     * Signs in with ChatGPT in the browser: a one-off listener on 127.0.0.1 receives the result,
     * then the plan's models are loaded. Returns an error to show, or null when connected.
     */
    suspend fun signInWithChatGpt(): String? {
        if (_signingIn.value) return null
        _signingIn.value = true
        try {
            val hostId = prefs.getString("chatgpt.hostId", null) ?: ChatGptAuth.newHostId().also { prefs.edit().putString("chatgpt.hostId", it).apply() }
            val savedClient = prefs.getString("chatgpt.clientId", null)
            val state = randomToken()
            val nonce = randomToken()
            val verifier = randomToken()
            val challenge = base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
            val server = withContext(Dispatchers.IO) { ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")) }
            val callback = try {
                server.soTimeout = 5 * 60_000
                val port = server.localPort
                val url = ChatGptAuth.authorizeUrl(savedClient, port, state, nonce, challenge, hostId, chatGptEmail())
                withContext(Dispatchers.Main) {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                awaitCallback(server, state, savedClient) to port
            } catch (e: java.net.SocketTimeoutException) {
                return "Sign-in timed out. Try again."
            } finally {
                withContext(Dispatchers.IO) { runCatching { server.close() } }
            }
            val (result, port) = callback
            val code = when (result) {
                is ChatGptAuth.Callback.Code -> result
                is ChatGptAuth.Callback.Failed -> return result.message
                else -> return "Sign-in didn't finish. Try again."
            }
            // Keep the app's registration even if the next step fails, so it isn't registered twice.
            prefs.edit().putString("chatgpt.clientId", code.clientId).apply()
            // Android cuts a background app's network, and REPULSE is behind the browser right now:
            // finish only once it's back in front (the browser page has an "Open REPULSE" button).
            bringToFront()
            if (!awaitForeground()) return "Sign-in didn't finish: open REPULSE again within 10 minutes of signing in."
            val (status, body) = send(ChatGptAuth.codeExchange(code.clientId, code.code, verifier, port))
                ?: run { delay(1_500); send(ChatGptAuth.codeExchange(code.clientId, code.code, verifier, port)) }
                ?: return "Couldn't reach ChatGPT. Check your connection."
            val tokens = ChatGptAuth.parseTokens(status, body, System.currentTimeMillis(), code.clientId, hostId, nonce, null)
            val connection = (tokens as? ChatGptAuth.TokenResult.Ok)?.connection ?: return (tokens as ChatGptAuth.TokenResult.Failed).message
            if (!connection.canUsePlan) return "You signed in, but didn't allow REPULSE to use your ChatGPT plan. Sign in again and allow it."
            val (mStatus, mBody) = send(AiModels.listRequest(AiProvider.CHATGPT_PLAN, connection.accessToken)) ?: return "Couldn't reach ChatGPT. Check your connection."
            val models = AiModels.parse(AiProvider.CHATGPT_PLAN, mStatus, mBody)
                ?: return if (mStatus == 403) "This ChatGPT account can't share its plan with apps (it needs Plus or Pro)." else "ChatGPT answered with error $mStatus."
            val model = AiModels.pick(AiProvider.CHATGPT_PLAN, models) ?: return "Your ChatGPT plan has no models available to apps."
            saveKey(AiProvider.CHATGPT_PLAN, connection.toJson())
            prefs.edit().putString("provider", AiProvider.CHATGPT_PLAN.name)
                .putString("model.${AiProvider.CHATGPT_PLAN.name}", model).putString("models.${AiProvider.CHATGPT_PLAN.name}", models.joinToString("\n")).apply()
            _settings.value = readSettings()
            resetChat()
            bringToFront()
            return null
        } finally {
            _signingIn.value = false
        }
    }

    /** Waits for the browser to come back to the listener; answers other requests with 404. */
    private suspend fun awaitCallback(server: ServerSocket, state: String, savedClient: String?): ChatGptAuth.Callback = withContext(Dispatchers.IO) {
        val back = "intent:#Intent;action=android.intent.action.MAIN;category=android.intent.category.LAUNCHER;package=${context.packageName};end"
        while (true) {
            server.accept().use { socket ->
                socket.soTimeout = 15_000
                val reader = socket.getInputStream().bufferedReader()
                val requestLine = reader.readLine().orEmpty()
                while (reader.readLine()?.isNotEmpty() == true) Unit // skip headers
                val parts = requestLine.split(" ")
                val result = if (parts.size >= 2 && parts[0] == "GET") ChatGptAuth.parseCallback(parts[1], state, savedClient) else ChatGptAuth.Callback.Ignore
                val out = socket.getOutputStream()
                if (result == ChatGptAuth.Callback.Ignore) {
                    out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                } else {
                    val page = ChatGptAuth.callbackPage(result is ChatGptAuth.Callback.Code, back).toByteArray()
                    out.write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nContent-Length: ${page.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(page)
                }
                out.flush()
                if (result != ChatGptAuth.Callback.Ignore) return@withContext result
            }
        }
        @Suppress("UNREACHABLE_CODE") ChatGptAuth.Callback.Ignore
    }

    /** Returns to REPULSE after the browser sign-in (Android may ignore this; the page has a button too). */
    /** Waits (up to 10 minutes) until REPULSE is on screen again; false when it never comes back. */
    private suspend fun awaitForeground(): Boolean = withTimeoutOrNull(10 * 60_000L) {
        while (true) {
            val info = android.app.ActivityManager.RunningAppProcessInfo()
            android.app.ActivityManager.getMyMemoryState(info)
            if (info.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) break
            delay(300)
        }
        delay(300) // let Android lift the background network block
        true
    } ?: false

    private fun bringToFront() {
        runCatching {
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }
        }
    }

    /**
     * The credential to send for [p]: the API key, or a fresh ChatGPT access token (refreshed when
     * it's about to expire). Null with a message when it can't be used.
     */
    private suspend fun credential(p: AiProvider): Pair<String?, String?> {
        val saved = loadKey(p) ?: return null to "Connect ${p.title} in AI settings first."
        if (!p.signIn) return saved to null
        return refreshLock.withLock {
            val c = ChatGptConnection.fromJson(loadKey(p)) ?: return@withLock null to "Sign in with ChatGPT again in AI settings."
            if (!c.needsRefresh(System.currentTimeMillis())) return@withLock c.accessToken to null
            val (status, body) = send(ChatGptAuth.refresh(c)) ?: return@withLock null to "Couldn't reach ChatGPT. Check your connection."
            when (val r = ChatGptAuth.parseTokens(status, body, System.currentTimeMillis(), c.clientId, c.hostId, null, c)) {
                is ChatGptAuth.TokenResult.Ok -> { saveKey(p, r.connection.toJson()); r.connection.accessToken to null }
                is ChatGptAuth.TokenResult.Failed -> {
                    if (r.signInAgain) withContext(Dispatchers.Main) { disconnect(p, revoke = false) }
                    null to r.message
                }
            }
        }
    }

    private fun randomToken(): String = base64Url(ByteArray(32).also { SecureRandom().nextBytes(it) })
    private fun base64Url(b: ByteArray): String = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    /** Checks [key] with the provider and keeps it only if it works. Returns an error to show, or null. */
    suspend fun connect(provider: AiProvider, key: String): String? {
        val trimmed = key.trim()
        if (trimmed.length < 20) return "That doesn't look like a full API key."
        val (status, body) = send(AiModels.listRequest(provider, trimmed)) ?: return "Couldn't reach ${provider.title}. Check your connection."
        val models = AiModels.parse(provider, status, body)
        if (models == null) return if (status == 401 || status == 400 || status == 403) "${provider.title} didn't accept that key." else "${provider.title} answered with error $status."
        val model = AiModels.pick(provider, models) ?: return "Your key works, but no chat models are available to it."
        saveKey(provider, trimmed)
        prefs.edit().putString("provider", provider.name).putString("model.${provider.name}", model).putString("models.${provider.name}", models.joinToString("\n")).apply()
        _settings.value = readSettings()
        resetChat()
        return null
    }

    fun models(p: AiProvider = settings.value.provider): List<String> =
        prefs.getString("models.${p.name}", null)?.split("\n")?.filter { it.isNotBlank() }.orEmpty()

    /** Forgets [p]'s key (or ChatGPT sign-in); the chat moves to another connected provider. */
    fun disconnect(p: AiProvider = settings.value.provider, revoke: Boolean = true) {
        if (p.signIn && revoke) ChatGptConnection.fromJson(loadKey(p))?.let { c ->
            // Ends the session at OpenAI too; best effort (you can also disconnect in ChatGPT settings).
            container.scope.launch { send(ChatGptAuth.revoke(c)) }
        }
        keyFile(p).delete()
        prefs.edit().remove("model.${p.name}").remove("models.${p.name}").apply()
        val other = AiProvider.entries.firstOrNull { it != p && keyFile(it).baseFile.exists() }
        if (settings.value.provider == p && other != null) prefs.edit().putString("provider", other.name).apply()
        _settings.value = readSettings()
        resetChat()
    }

    fun resetChat() {
        job?.cancel()
        chat = null
        _messages.value = emptyList()
        _busy.value = false
    }

    /** Asks [question]; the reply shows up in [messages]. */
    fun ask(question: String) {
        if (question.isBlank() || _busy.value) return
        val s = settings.value
        if (loadKey(s.provider) == null) return
        _busy.value = true
        job = container.scope.launch {
            try {
                val (key, problem) = credential(s.provider)
                if (key == null) {
                    withContext(Dispatchers.Main) {
                        val c = chat ?: AiChat(s.provider, s.model, "").also { chat = it }
                        c.cannotAsk(question, problem ?: "Couldn't connect.")
                        _messages.value = c.messages
                    }
                    return@launch
                }
                val c = withContext(Dispatchers.Main) { (chat ?: AiChat(s.provider, s.model, key).also { chat = it }).also { it.updateKey(key) } }
                val snapshot = snapshot()
                var request: AiHttpRequest = withContext(Dispatchers.Main) { c.ask(question, snapshot).also { _messages.value = c.messages } }
                while (true) {
                    val reply = send(request)
                    val step = withContext(Dispatchers.Main) {
                        (if (reply == null) c.failed("Couldn't reach ${s.provider.title}. Check your connection and try again.") else c.receive(reply.first, reply.second, snapshot))
                            .also { _messages.value = c.messages }
                    }
                    if (step is AiStep.Failed && step.signInAgain) withContext(Dispatchers.Main) { disconnect(s.provider, revoke = false) }
                    if (step is AiStep.Send) request = step.request else break
                }
            } finally {
                _busy.value = false
            }
        }
    }

    /** Your data as the AI sees it, read fresh for each question. */
    suspend fun snapshot(): AiSnapshot {
        val now = Instant.now()
        val exercises = container.exercises.value.associateBy { it.id }
        val unit = container.userSettings.value.weightUnit
        val weight = container.cardio.weight.value
        val finished = container.sessions.finishedSince(Instant.EPOCH)
        val workouts = finished.map { s ->
            val kcal = container.caloriesFor(s, weight)
            val hr = container.heartRates.observeSamples(s.id).first().map { it.bpm }
            AiWorkout.from(s, exercises, unit, kcal?.active, kcal?.measured == true, hr, container.cardio.distanceFor(s))
        }
        val screenText = listOfNotNull(screen.value, screenSession.value?.let { "workout id ${it.value}" }).joinToString(" – ").ifEmpty { null }
        return AiSnapshot(
            nowMs = now.toEpochMilli(),
            utcOffsetSec = ZoneId.systemDefault().rules.getOffset(now).totalSeconds,
            platform = "Android",
            goal = settings.value.goal,
            unit = unit,
            bodyWeightKg = weight,
            workouts = workouts,
            bests = personalBests(finished, exercises),
            screen = screenText,
        )
    }

    private suspend fun send(r: AiHttpRequest): Pair<Int, String>? = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(r.url).openConnection() as HttpURLConnection).apply {
                requestMethod = r.method
                connectTimeout = 15_000
                readTimeout = 90_000
                r.headers.forEach { (k, v) -> setRequestProperty(k, v) }
                if (r.body != null) doOutput = true
            }
            try {
                r.body?.let { b -> conn.outputStream.use { it.write(b.toByteArray()) } }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                code to text
            } finally {
                conn.disconnect()
            }
        } catch (e: java.io.IOException) {
            Log.w(TAG, "AI request failed: ${e.javaClass.simpleName}")
            null
        }
    }

    // ---- API key, encrypted at rest ----

    private fun keystore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun secret(create: Boolean): SecretKey? {
        (keystore().getKey(ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) return null
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
            generateKey()
        }
    }

    private fun saveKey(p: AiProvider, key: String) {
        val keyFile = keyFile(p)
        val bytes = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, secret(true))
            iv + doFinal(key.toByteArray())
        }
        val out = keyFile.startWrite()
        try {
            out.write(bytes)
            keyFile.finishWrite(out)
        } catch (e: java.io.IOException) {
            keyFile.failWrite(out)
            throw e
        }
    }

    private fun loadKey(p: AiProvider): String? = runCatching {
        val keyFile = keyFile(p)
        if (!keyFile.baseFile.exists()) return null
        val bytes = keyFile.readFully()
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, secret(false) ?: return null, GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            String(doFinal(bytes, 12, bytes.size - 12))
        }
    }.getOrNull()

    companion object {
        private const val TAG = "RepulseAi"
        private const val ALIAS = "repulse-ai-key-v1"
        val GOALS = listOf("Build muscle & strength", "Fat loss & conditioning", "Endurance & running pace", "General fitness & recovery")
    }
}
