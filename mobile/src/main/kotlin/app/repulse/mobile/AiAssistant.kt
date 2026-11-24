package app.repulse.mobile

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Log
import app.repulse.core.ai.AiChat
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
import java.io.File
import java.net.HttpURLConnection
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
        // Version 0.5.0 kept one key in ai-key.bin; it belongs to the provider chosen then.
        val old = AtomicFile(File(context.noBackupFilesDir, "ai-key.bin"))
        if (old.baseFile.exists()) {
            val p = runCatching { AiProvider.valueOf(prefs.getString("provider", null) ?: "") }.getOrDefault(AiProvider.GEMINI)
            if (!keyFile(p).baseFile.exists()) old.baseFile.renameTo(keyFile(p).baseFile) else old.delete()
            prefs.getString("model", null)?.let { prefs.edit().putString("model.${p.name}", it).putString("models.${p.name}", prefs.getString("models", "")).remove("model").remove("models").apply() }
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
        val provider = runCatching { AiProvider.valueOf(prefs.getString("provider", null) ?: "") }.getOrDefault(AiProvider.GEMINI)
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

    /** Forgets [p]'s key; the chat moves to the other provider if that one is connected. */
    fun disconnect(p: AiProvider = settings.value.provider) {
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
        val key = loadKey(s.provider) ?: return
        val c = chat ?: AiChat(s.provider, s.model, key).also { chat = it }
        _busy.value = true
        job = container.scope.launch {
            try {
                val snapshot = snapshot()
                var request: AiHttpRequest = withContext(Dispatchers.Main) { c.ask(question, snapshot).also { _messages.value = c.messages } }
                while (true) {
                    val reply = send(request)
                    val step = withContext(Dispatchers.Main) {
                        (if (reply == null) c.failed("Couldn't reach ${s.provider.title}. Check your connection and try again.") else c.receive(reply.first, reply.second, snapshot))
                            .also { _messages.value = c.messages }
                    }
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
