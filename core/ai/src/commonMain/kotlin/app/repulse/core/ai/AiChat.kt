package app.repulse.core.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Where the questions go. Each uses your own API key, made with your Google or OpenAI account. */
enum class AiProvider(val title: String, val keyHint: String, val keyUrl: String) {
    GEMINI("Gemini", "Free key from Google AI Studio", "https://aistudio.google.com/app/apikey"),
    OPENAI("ChatGPT (OpenAI)", "Key from the OpenAI platform (billed separately from ChatGPT Plus)", "https://platform.openai.com/api-keys"),
}

/** An HTTP request for the app to send. [body] is null for GET. */
data class AiHttpRequest(val method: String, val url: String, val headers: Map<String, String>, val body: String?)

/** A message shown in the chat. */
data class AiMessage(val fromUser: Boolean, val text: String, val isError: Boolean = false)

/** What to do after a reply arrives. */
sealed class AiStep {
    /** The AI asked to look something up; the tool already ran, so send this request next. */
    data class Send(val request: AiHttpRequest) : AiStep()
    data class Reply(val text: String) : AiStep()
    data class Failed(val message: String) : AiStep()
}

private val json = Json { ignoreUnknownKeys = true }

/**
 * One conversation with Gemini or ChatGPT. Not thread-safe: call it from one thread (the UI).
 *
 * The app calls [ask], sends the returned request, and passes the reply to [receive] until it gets
 * a [AiStep.Reply] or [AiStep.Failed]. Every request carries a fresh summary of your training from
 * the [AiSnapshot] you pass, and the AI can call [AiContext.TOOLS] for more.
 */
class AiChat(val provider: AiProvider, val model: String, private val apiKey: String) {
    /** Provider-format messages, grouped by question so old ones can be dropped whole. */
    private val exchanges = mutableListOf<MutableList<JsonObject>>()
    private val visible = mutableListOf<AiMessage>()
    private var toolRounds = 0

    val messages: List<AiMessage> get() = visible.toList()

    fun clear() {
        exchanges.clear()
        visible.clear()
    }

    /** Starts a question; send the returned request. */
    fun ask(question: String, snapshot: AiSnapshot): AiHttpRequest {
        val text = question.trim()
        visible += AiMessage(true, text)
        toolRounds = 0
        exchanges += mutableListOf(
            when (provider) {
                AiProvider.GEMINI -> buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") { add(buildJsonObject { put("text", text) }) }
                }
                AiProvider.OPENAI -> buildJsonObject { put("role", "user"); put("content", text) }
            },
        )
        while (exchanges.size > MAX_EXCHANGES) exchanges.removeAt(0)
        return request(snapshot)
    }

    /** Handles a network failure (no reply at all). */
    fun failed(message: String): AiStep.Failed = fail(message)

    /** Handles the HTTP reply to the last request. */
    fun receive(status: Int, body: String, snapshot: AiSnapshot): AiStep {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        if (status !in 200..299 || root == null) return fail(errorText(status, root))
        return when (provider) {
            AiProvider.GEMINI -> receiveGemini(root, snapshot)
            AiProvider.OPENAI -> receiveOpenAi(root, snapshot)
        }
    }

    private fun receiveGemini(root: JsonObject, snapshot: AiSnapshot): AiStep {
        val candidate = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
        val content = candidate?.get("content") as? JsonObject
        val parts = content?.get("parts") as? JsonArray
        if (content == null || parts == null) {
            val reason = candidate?.get("finishReason")?.jsonPrimitive?.contentOrNull
                ?: (root["promptFeedback"] as? JsonObject)?.get("blockReason")?.jsonPrimitive?.contentOrNull
            return fail("Gemini didn't answer" + (reason?.let { " ($it)" } ?: "") + ". Try asking another way.")
        }
        // Keep the model's turn exactly as sent: Gemini needs its thought signatures back.
        current() += content
        val calls = parts.mapNotNull { (it as? JsonObject)?.get("functionCall") as? JsonObject }
        if (calls.isNotEmpty()) {
            if (++toolRounds > MAX_TOOL_ROUNDS) return fail("The AI kept looking things up without answering. Try a more specific question.")
            current() += buildJsonObject {
                put("role", "user")
                putJsonArray("parts") {
                    for (call in calls) {
                        val name = call["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val result = AiContext.runTool(name, args(call["args"]), snapshot)
                        add(
                            buildJsonObject {
                                putJsonObject("functionResponse") {
                                    call["id"]?.let { put("id", it) }
                                    put("name", name)
                                    putJsonObject("response") { put("result", result) }
                                }
                            },
                        )
                    }
                }
            }
            return AiStep.Send(request(snapshot))
        }
        val text = parts.mapNotNull { p ->
            val o = p as? JsonObject ?: return@mapNotNull null
            if ((o["thought"] as? JsonPrimitive)?.contentOrNull == "true") null else o["text"]?.jsonPrimitive?.contentOrNull
        }.joinToString("").trim()
        return reply(text)
    }

    private fun receiveOpenAi(root: JsonObject, snapshot: AiSnapshot): AiStep {
        val message = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message") as? JsonObject
            ?: return fail("ChatGPT didn't answer. Try again.")
        current() += JsonObject(message.filterValues { it !is JsonNull })
        val calls = (message["tool_calls"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        if (calls.isNotEmpty()) {
            if (++toolRounds > MAX_TOOL_ROUNDS) return fail("The AI kept looking things up without answering. Try a more specific question.")
            for (call in calls) {
                val fn = call["function"] as? JsonObject
                val name = fn?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
                val argText = fn?.get("arguments")?.jsonPrimitive?.contentOrNull.orEmpty()
                val result = AiContext.runTool(name, args(runCatching { json.parseToJsonElement(argText) }.getOrNull()), snapshot)
                current() += buildJsonObject {
                    put("role", "tool")
                    put("tool_call_id", call["id"]?.jsonPrimitive?.contentOrNull.orEmpty())
                    put("content", result)
                }
            }
            return AiStep.Send(request(snapshot))
        }
        val text = (message["content"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        return reply(text)
    }

    private fun reply(text: String): AiStep {
        if (text.isEmpty()) return fail("The AI sent an empty answer. Try again.")
        visible += AiMessage(false, text)
        return AiStep.Reply(text)
    }

    /** Shows [message] and forgets the unanswered question, so the conversation stays valid. */
    private fun fail(message: String): AiStep.Failed {
        exchanges.removeLastOrNull()
        visible += AiMessage(false, message, isError = true)
        return AiStep.Failed(message)
    }

    private fun current(): MutableList<JsonObject> = exchanges.last()

    private fun errorText(status: Int, root: JsonObject?): String {
        val err = root?.get("error")
        val detail = ((err as? JsonObject)?.get("message") as? JsonPrimitive)?.contentOrNull ?: (err as? JsonPrimitive)?.contentOrNull
        val name = provider.title
        val what = when {
            status == 401 || status == 403 || detail?.contains("API key", ignoreCase = true) == true -> "$name didn't accept your API key. Check it in AI settings."
            status == 429 -> "$name says you've hit a usage limit. Wait a minute, or check your plan or billing."
            status == 404 -> "$name doesn't offer the model \"$model\". Pick another one in AI settings."
            status >= 500 -> "$name is having trouble right now. Try again shortly."
            else -> "$name couldn't answer (error $status)."
        }
        return if (detail.isNullOrBlank()) what else "$what\n\n${detail.take(300)}"
    }

    /** The next request: system summary, the conversation so far, and the tools. */
    fun request(snapshot: AiSnapshot): AiHttpRequest {
        val system = AiContext.system(snapshot)
        val turns = exchanges.flatten()
        return when (provider) {
            AiProvider.GEMINI -> AiHttpRequest(
                "POST", "$GEMINI_BASE/models/${model.removePrefix("models/")}:generateContent",
                mapOf("x-goog-api-key" to apiKey, "Content-Type" to "application/json"),
                buildJsonObject {
                    putJsonObject("systemInstruction") { putJsonArray("parts") { add(buildJsonObject { put("text", system) }) } }
                    put("contents", JsonArray(turns))
                    putJsonArray("tools") {
                        add(buildJsonObject { putJsonArray("functionDeclarations") { AiContext.TOOLS.forEach { add(toolSchema(it, gemini = true)) } } })
                    }
                }.toString(),
            )
            AiProvider.OPENAI -> AiHttpRequest(
                "POST", "$OPENAI_BASE/chat/completions",
                mapOf("Authorization" to "Bearer $apiKey", "Content-Type" to "application/json"),
                buildJsonObject {
                    put("model", model)
                    putJsonArray("messages") {
                        add(buildJsonObject { put("role", "system"); put("content", system) })
                        turns.forEach { add(it) }
                    }
                    putJsonArray("tools") {
                        AiContext.TOOLS.forEach { t -> add(buildJsonObject { put("type", "function"); put("function", toolSchema(t, gemini = false)) }) }
                    }
                }.toString(),
            )
        }
    }

    companion object {
        const val GEMINI_BASE = "https://generativelanguage.googleapis.com/v1beta"
        const val OPENAI_BASE = "https://api.openai.com/v1"
        /** Older questions are forgotten after this many, keeping requests small. */
        const val MAX_EXCHANGES = 12
        const val MAX_TOOL_ROUNDS = 5

        internal fun args(e: JsonElement?): Map<String, String> =
            (e as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }?.toMap().orEmpty()

        private fun toolSchema(t: AiContext.Tool, gemini: Boolean): JsonObject = buildJsonObject {
            put("name", t.name)
            put("description", t.description)
            if (t.params.isEmpty() && gemini) return@buildJsonObject
            putJsonObject("parameters") {
                put("type", "object")
                putJsonObject("properties") {
                    t.params.forEach { p -> putJsonObject(p.name) { put("type", p.type); put("description", p.description) } }
                }
                val required = t.params.filter { it.required }
                if (required.isNotEmpty()) putJsonArray("required") { required.forEach { add(it.name) } }
            }
        }
    }
}

/** Listing the models your key can use, and picking a sensible default. */
object AiModels {
    fun listRequest(provider: AiProvider, apiKey: String): AiHttpRequest = when (provider) {
        AiProvider.GEMINI -> AiHttpRequest("GET", "${AiChat.GEMINI_BASE}/models?pageSize=1000", mapOf("x-goog-api-key" to apiKey), null)
        AiProvider.OPENAI -> AiHttpRequest("GET", "${AiChat.OPENAI_BASE}/models", mapOf("Authorization" to "Bearer $apiKey"), null)
    }

    private val geminiSkip = listOf("embedding", "tts", "image", "audio", "live", "aqa", "robotics", "computer-use", "veo", "imagen", "gemma", "learnlm")
    private val openAiSkip = listOf("audio", "realtime", "image", "tts", "transcribe", "search", "embedding", "instruct", "codex", "dall-e", "whisper", "moderation", "babbage", "davinci", "sora")

    /** Chat models in the list reply, best guesses first. Null when the reply is an error. */
    fun parse(provider: AiProvider, status: Int, body: String): List<String>? {
        if (status !in 200..299) return null
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val ids = when (provider) {
            AiProvider.GEMINI -> (root["models"] as? JsonArray).orEmpty().mapNotNull { m ->
                val o = m as? JsonObject ?: return@mapNotNull null
                val methods = (o["supportedGenerationMethods"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
                o["name"]?.jsonPrimitive?.contentOrNull?.removePrefix("models/")?.takeIf { "generateContent" in methods }
            }.filter { id -> id.startsWith("gemini") && geminiSkip.none { id.contains(it) } }
            AiProvider.OPENAI -> (root["data"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull }
                .filter { id -> id.startsWith("gpt-") && openAiSkip.none { id.contains(it) } }
        }
        return ids.distinct().sortedWith(compareByDescending<String> { score(provider, it) }.thenByDescending { version(it) }.thenBy { it.length })
    }

    /** The default pick: the newest fast, everyday model. */
    fun pick(provider: AiProvider, models: List<String>): String? = models.firstOrNull()

    private fun version(id: String): Double =
        Regex("""(?:gemini|gpt)-(\d+(?:\.\d+)?)""").find(id)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0

    private fun score(provider: AiProvider, id: String): Int {
        var s = 0
        val dated = Regex("""\d{4}-\d{2}-\d{2}|-\d{3,4}$""").containsMatchIn(id)
        if (dated) s -= 2
        if (id.contains("preview") || id.contains("exp")) s -= 3
        when (provider) {
            AiProvider.GEMINI -> { if (id.contains("flash")) s += 4; if (id.contains("lite")) s -= 2; if (id.contains("latest")) s -= 1 }
            AiProvider.OPENAI -> { if (id.contains("mini")) s += 4; if (id.contains("nano")) s -= 1; if (id.contains("chat")) s -= 1 }
        }
        return s
    }
}

private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
