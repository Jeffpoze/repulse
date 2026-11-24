package app.repulse.core.ai

import app.repulse.core.model.WeightUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ChatGptAuthTest {
    private fun idToken(vararg claims: Pair<String, String>): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        val payload = claims.joinToString(",", "{", "}") { (k, v) -> "\"$k\":\"$v\"" }
        return enc.encodeToString("{\"alg\":\"RS256\"}".toByteArray()) + "." + enc.encodeToString(payload.toByteArray()) + ".sig"
    }

    @Test fun authorizeUrlRegistersOnFirstSignIn() {
        val url = ChatGptAuth.authorizeUrl(null, 51234, "st", "no", "ch", "urn:uuid:abc")
        assertTrue(url.startsWith("https://auth.openai.com/api/accounts/authorize?client_id=dynamic_agent_client&"))
        assertTrue(url, url.contains("redirect_uri=http%3A%2F%2F127.0.0.1%3A51234%2Fauth%2Fcallback"))
        assertTrue(url.contains("scope=openid%20profile%20email%20offline_access%20resource.invoke%20chatgpt.tokens.use.direct"))
        assertTrue(url.contains("agent_name_hint=REPULSE") && url.contains("code_challenge_method=S256") && url.contains("ext_agent_host_id=urn%3Auuid%3Aabc"))
        val again = ChatGptAuth.authorizeUrl("oaiapp_1", 51234, "st", "no", "ch", "urn:uuid:abc", "me@x.com")
        assertTrue(again.contains("client_id=oaiapp_1") && !again.contains("agent_name_hint") && again.contains("login_hint=me%40x.com"))
    }

    @Test fun callbackChecksPathStateAndClient() {
        assertEquals(ChatGptAuth.Callback.Ignore, ChatGptAuth.parseCallback("/favicon.ico", "st", null))
        assertEquals(ChatGptAuth.Callback.Ignore, ChatGptAuth.parseCallback("/auth/callback?code=c&state=other&client_id=oaiapp_1", "st", null))
        assertEquals(ChatGptAuth.Callback.Code("c%1", "oaiapp_1"), ChatGptAuth.parseCallback("/auth/callback?code=c%251&state=st&client_id=oaiapp_1", "st", null))
        assertEquals(ChatGptAuth.Callback.Code("c", "oaiapp_1"), ChatGptAuth.parseCallback("/auth/callback?code=c&state=st", "st", "oaiapp_1"))
        assertTrue(ChatGptAuth.parseCallback("/auth/callback?error=access_denied&state=st", "st", null) is ChatGptAuth.Callback.Failed)
        assertTrue(ChatGptAuth.parseCallback("/auth/callback?code=c&state=st&client_id=dynamic_agent_client", "st", null) is ChatGptAuth.Callback.Failed)
        assertTrue(ChatGptAuth.parseCallback("/auth/callback?code=c&state=st&client_id=oaiapp_2", "st", "oaiapp_1") is ChatGptAuth.Callback.Failed)
    }

    @Test fun tokensAreCheckedAndSaved() {
        val id = idToken("iss" to "https://auth.openai.com", "aud" to "oaiapp_1", "nonce" to "no", "sub" to "user-1", "email" to "me@x.com")
        val body = """{"access_token":"AT","refresh_token":"RT","id_token":"$id","token_type":"Bearer","expires_in":3600,"scope":"openid email offline_access resource.invoke chatgpt.tokens.use.direct"}"""
        val ok = ChatGptAuth.parseTokens(200, body, 1_000, "oaiapp_1", "urn:uuid:h", "no", null) as ChatGptAuth.TokenResult.Ok
        val c = ok.connection
        assertEquals(3_601_000L, c.expiresAtMs)
        assertTrue(c.canUsePlan)
        assertEquals("me@x.com", c.email)
        assertEquals(c, ChatGptConnection.fromJson(c.toJson()))
        assertTrue(ChatGptAuth.parseTokens(200, body, 1_000, "oaiapp_1", "h", "WRONG", null) is ChatGptAuth.TokenResult.Failed)

        // A refresh may omit the ID token and scope; the earlier ones carry over.
        val refreshed = ChatGptAuth.parseTokens(200, """{"access_token":"AT2","refresh_token":"RT2","token_type":"bearer","expires_in":3600}""", 5_000, "oaiapp_1", "h", null, c)
        assertEquals("AT2", (refreshed as ChatGptAuth.TokenResult.Ok).connection.accessToken)
        assertTrue(refreshed.connection.canUsePlan)
        val expired = ChatGptAuth.parseTokens(400, """{"error":"invalid_grant"}""", 0, "oaiapp_1", "h", null, c) as ChatGptAuth.TokenResult.Failed
        assertTrue(expired.signInAgain)
        assertTrue(ChatGptAuth.refresh(c).body!!.contains("grant_type=refresh_token&client_id=oaiapp_1&refresh_token=RT"))
    }

    private val snapshot = AiSnapshot(1_795_521_600_000L, 0, "Android", "Build muscle", WeightUnit.LB, null,
        listOf(AiWorkout("w1", "Full body", 1_795_435_200_000L, 1800, null, false, null, null, 0.0,
            listOf(AiSet("Chest press", null, listOf("Chest"), 12, "L 50 · R 50 lb nominal", null, null, null)))), emptyList())

    private fun sse(vararg events: String) = events.joinToString("") { "event: x\ndata: $it\n\n" }

    @Test fun planChatUsesResponsesWithToolsThenAnswers() {
        val chat = AiChat(AiProvider.CHATGPT_PLAN, "gpt-plan", "AT")
        val first = chat.ask("What did I do?", snapshot)
        assertTrue(first.url.endsWith("/v1/responses"))
        val body = Json.parseToJsonElement(first.body!!).jsonObject
        assertEquals("false", body["store"]!!.jsonPrimitive.content)
        assertEquals("true", body["stream"]!!.jsonPrimitive.content)
        assertTrue(body["instructions"]!!.jsonPrimitive.content.contains("Full body"))
        assertEquals("function", body["tools"]!!.jsonArray[0].jsonObject["type"]!!.jsonPrimitive.content)

        val call = sse(
            """{"type":"response.created"}""",
            """{"type":"response.completed","response":{"output":[{"type":"reasoning","id":"rs_1"},{"type":"function_call","id":"fc_1","call_id":"c1","name":"get_workout","arguments":"{\"id\":\"w1\"}"}]}}""",
        )
        val step = chat.receive(200, call, snapshot) as AiStep.Send
        val input = Json.parseToJsonElement(step.request.body!!).jsonObject["input"]!!.jsonArray
        assertEquals(3, input.size)
        assertFalse("no stored ids are sent back", input[1].toString().contains("fc_1"))
        assertTrue(input[2].toString().contains("set 1: 12 reps"))

        val answer = sse("""{"type":"response.output_text.delta","delta":"Full "}""", """{"type":"response.output_text.delta","delta":"body."}""", """{"type":"response.completed","response":{"output":[]}}""")
        assertEquals(AiStep.Reply("Full body."), chat.receive(200, answer, snapshot))
    }

    @Test fun planDropsToolsWhenRefusedAndExplainsLimits() {
        val chat = AiChat(AiProvider.CHATGPT_PLAN, "gpt-plan", "AT")
        chat.ask("Hi", snapshot)
        val retry = chat.receive(400, """{"error":{"code":"subscription_sharing_unsupported_capability","param":"tools"}}""", snapshot) as AiStep.Send
        val body = Json.parseToJsonElement(retry.request.body!!).jsonObject
        assertFalse(body.containsKey("tools"))
        assertEquals(1, body["input"]!!.jsonArray.size)

        val limited = chat.receive(200, sse("""{"type":"response.failed","response":{"error":{"code":"subscription_sharing_usage_limit_exceeded"}}}"""), snapshot) as AiStep.Failed
        assertTrue(limited.message.contains("limit"))
        chat.ask("Again", snapshot)
        assertTrue((chat.receive(401, "{}", snapshot) as AiStep.Failed).signInAgain)
        assertEquals(AiStep.Failed("The connection to ChatGPT was interrupted. Try again."), chat.ask("x", snapshot).let { chat.receive(200, sse("""{"type":"response.output_text.delta","delta":"par"}"""), snapshot) })
    }

    @Test fun planModelsKeepChatGptOrder() {
        val list = AiModels.parse(AiProvider.CHATGPT_PLAN, 200, """{"models":[{"slug":"gpt-b","display_name":"B","visibility":"list"},{"slug":"gpt-hidden","visibility":"hide"},{"slug":"gpt-a","display_name":"A","visibility":"list"}]}""")
        assertEquals(listOf("gpt-b", "gpt-a"), list)
    }
}
