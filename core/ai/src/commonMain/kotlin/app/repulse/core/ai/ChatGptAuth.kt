package app.repulse.core.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * "Sign in with ChatGPT": lets the AI coach use your ChatGPT Plus or Pro plan instead of an API key
 * (OpenAI's plan sharing for personal projects). This is the protocol part both apps share: the
 * sign-in link, the callback check, the token requests and the saved connection. Each app opens
 * the browser, runs the one-off loopback listener on 127.0.0.1, and makes PKCE values (it needs
 * the platform's crypto). Usage counts against your plan's limits; it can't see your ChatGPT chats.
 */
object ChatGptAuth {
    const val ISSUER = "https://auth.openai.com"
    const val AUTHORIZE = "$ISSUER/api/accounts/authorize"
    const val TOKEN = "$ISSUER/api/accounts/oauth/token"
    const val REVOKE = "$ISSUER/api/accounts/oauth/revoke"
    const val RESOURCE = "https://api.openai.com/v1"
    const val SCOPES = "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct"
    const val PLAN_SCOPE = "chatgpt.tokens.use.direct"
    const val CALLBACK_PATH = "/auth/callback"
    const val APP_NAME = "REPULSE"
    /** First sign-in registers this install; OpenAI then issues the app's own client ID. */
    const val REGISTER_CLIENT = "dynamic_agent_client"
    const val USAGE_URL = "https://chatgpt.com/settings/usage"

    private val json = Json { ignoreUnknownKeys = true }

    fun redirectUri(port: Int) = "http://127.0.0.1:$port$CALLBACK_PATH"

    /** A stable, anonymous ID for this install (sent so OpenAI can tell your devices apart). */
    fun newHostId(): String = "urn:uuid:" + app.repulse.core.model.randomId().lowercase()

    /** The link to open in the browser. [clientId] is null on the very first sign-in. */
    fun authorizeUrl(
        clientId: String?,
        port: Int,
        state: String,
        nonce: String,
        codeChallenge: String,
        hostId: String,
        loginHint: String? = null,
    ): String {
        val params = buildList {
            add("client_id" to (clientId ?: REGISTER_CLIENT))
            add("response_type" to "code")
            add("redirect_uri" to redirectUri(port))
            add("scope" to SCOPES)
            add("resource" to RESOURCE)
            add("state" to state)
            add("nonce" to nonce)
            add("code_challenge_method" to "S256")
            add("code_challenge" to codeChallenge)
            add("ext_agent_host_id" to hostId)
            if (clientId == null) add("agent_name_hint" to APP_NAME)
            loginHint?.let { add("login_hint" to it) }
        }
        return AUTHORIZE + "?" + params.joinToString("&") { (k, v) -> "$k=${encode(v)}" }
    }

    /** What came back to the loopback listener. */
    sealed class Callback {
        data class Code(val code: String, val clientId: String) : Callback()
        data class Failed(val message: String) : Callback()
        /** Not our callback (wrong path or state): answer 404 and keep waiting. */
        data object Ignore : Callback()
    }

    /**
     * Checks a request line target such as "/auth/callback?code=…&state=…" against the [state] this
     * sign-in sent. [savedClientId] is the app's client ID from an earlier sign-in, if any.
     */
    fun parseCallback(target: String, state: String, savedClientId: String?): Callback {
        val path = target.substringBefore('?')
        if (path != CALLBACK_PATH) return Callback.Ignore
        val query = parseQuery(target.substringAfter('?', ""))
        if (query["state"]?.singleOrNull() != state) return Callback.Ignore
        query["error"]?.firstOrNull()?.let { err ->
            return Callback.Failed(if (err == "access_denied") "Sign-in was cancelled." else "ChatGPT sign-in failed ($err).")
        }
        val code = query["code"]?.singleOrNull()
        val returned = query["client_id"]?.singleOrNull()
        val clientId = returned ?: savedClientId
        if (code.isNullOrEmpty() || clientId.isNullOrEmpty() || clientId == REGISTER_CLIENT ||
            !Regex("^[A-Za-z0-9_-]{1,200}$").matches(clientId) ||
            (savedClientId != null && returned != null && returned != savedClientId)
        ) return Callback.Failed("ChatGPT didn't finish connecting REPULSE. Try signing in again.")
        return Callback.Code(code, clientId)
    }

    /** The page the browser shows after signing in. [returnLink] can take you back to the app. */
    fun callbackPage(ok: Boolean, returnLink: String?): String {
        val title = if (ok) "Signed in to ChatGPT" else "Sign-in didn't finish"
        val body = if (ok) "Go back to REPULSE: your AI coach now uses your ChatGPT plan." else "Go back to REPULSE and try again."
        val button = returnLink?.let { "<p><a href=\"$it\" style=\"display:inline-block;padding:14px 22px;border-radius:24px;background:#55E6B1;color:#032A1C;text-decoration:none;font-weight:600\">Open REPULSE</a></p>" } ?: ""
        return "<!doctype html><html lang=\"en\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<title>$title</title><body style=\"font:17px system-ui;max-width:32rem;margin:18vh auto;padding:24px;background:#000;color:#F2F4F5\">" +
            "<h1 style=\"font-size:26px\">$title</h1><p>$body</p>$button</body></html>"
    }

    fun codeExchange(clientId: String, code: String, verifier: String, port: Int) = form(
        TOKEN,
        "grant_type" to "authorization_code", "client_id" to clientId, "code" to code,
        "code_verifier" to verifier, "redirect_uri" to redirectUri(port), "resource" to RESOURCE,
    )

    fun refresh(c: ChatGptConnection) = form(
        TOKEN,
        "grant_type" to "refresh_token", "client_id" to c.clientId, "refresh_token" to c.refreshToken, "resource" to RESOURCE,
    )

    fun revoke(c: ChatGptConnection) = form(
        REVOKE,
        "token" to c.refreshToken, "token_type_hint" to "refresh_token", "client_id" to c.clientId,
    )

    /** Result of a token request: the connection, or why it failed (and whether to sign in again). */
    sealed class TokenResult {
        data class Ok(val connection: ChatGptConnection) : TokenResult()
        data class Failed(val message: String, val signInAgain: Boolean) : TokenResult()
    }

    /**
     * Reads a token reply. For a new sign-in pass [nonce] (checked against the ID token) and no
     * [previous]; for a refresh pass [previous] (its scopes and identity carry over).
     */
    fun parseTokens(status: Int, body: String, nowMs: Long, clientId: String, hostId: String, nonce: String?, previous: ChatGptConnection?): TokenResult {
        val data = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        if (status !in 200..299 || data == null) {
            val code = (data?.get("error") as? JsonPrimitive)?.contentOrNull
                ?: ((data?.get("error") as? JsonObject)?.get("code") as? JsonPrimitive)?.contentOrNull
            val reSign = code in setOf("invalid_grant", "invalid_refresh_token", "token_expired", "refresh_token_expired", "refresh_token_invalidated", "refresh_token_reused") || status == 401
            return TokenResult.Failed(
                if (reSign) "Your ChatGPT sign-in has expired. Sign in again in AI settings." else "ChatGPT sign-in failed" + (code?.let { " ($it)" } ?: " (error $status)") + ". Try again.",
                reSign,
            )
        }
        val access = data.str("access_token")
        val refresh = data.str("refresh_token") ?: previous?.refreshToken
        val expiresIn = (data["expires_in"] as? JsonPrimitive)?.longOrNull
        val scopes = (data.str("scope") ?: previous?.scopes?.joinToString(" ")).orEmpty().split(" ").filter { it.isNotBlank() }
        if (access.isNullOrEmpty() || refresh.isNullOrEmpty() || expiresIn == null || expiresIn <= 0 ||
            !data.str("token_type").equals("bearer", ignoreCase = true)
        ) return TokenResult.Failed("ChatGPT returned incomplete sign-in details. Sign in again.", true)

        val idToken = data.str("id_token")
        var email = previous?.email
        var subject = previous?.subject
        if (idToken != null) {
            val claims = idClaims(idToken) ?: return TokenResult.Failed("ChatGPT returned an unreadable identity. Sign in again.", true)
            // Received straight from the token endpoint over TLS, so the issuer is trusted without
            // checking the signature (OpenID Connect Core 3.1.3.7); the claims must still match.
            val aud = claims["aud"]
            val audOk = (aud as? JsonPrimitive)?.contentOrNull == clientId || (aud as? JsonArray)?.any { (it as? JsonPrimitive)?.contentOrNull == clientId } == true
            if (claims.str("iss") != ISSUER || !audOk || (nonce != null && claims.str("nonce") != nonce) ||
                (previous?.subject != null && claims.str("sub") != previous.subject)
            ) return TokenResult.Failed("The ChatGPT identity didn't match. Sign in again.", true)
            email = claims.str("email") ?: email
            subject = claims.str("sub") ?: subject
        } else if (previous == null) {
            return TokenResult.Failed("ChatGPT didn't return your identity. Try signing in again.", true)
        }
        return TokenResult.Ok(
            ChatGptConnection(
                clientId = clientId, hostId = hostId, accessToken = access, refreshToken = refresh,
                expiresAtMs = nowMs + expiresIn * 1000, scopes = scopes, email = email, subject = subject,
            ),
        )
    }

    @OptIn(ExperimentalEncodingApi::class)
    internal fun idClaims(idToken: String): JsonObject? = runCatching {
        val payload = idToken.split(".")[1]
        val bytes = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(payload)
        json.parseToJsonElement(bytes.decodeToString()).jsonObject
    }.getOrNull()

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun form(url: String, vararg fields: Pair<String, String>) = AiHttpRequest(
        "POST", url,
        mapOf("Content-Type" to "application/x-www-form-urlencoded", "Accept" to "application/json"),
        fields.joinToString("&") { (k, v) -> "$k=${encode(v)}" },
    )

    /** Percent-encodes per RFC 3986 (unreserved characters stay as they are). */
    fun encode(s: String): String = buildString {
        for (b in s.encodeToByteArray()) {
            val c = b.toInt() and 0xFF
            if (c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code || c == '-'.code || c == '.'.code || c == '_'.code || c == '~'.code) append(c.toChar())
            else append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
        }
    }

    private fun decode(s: String): String {
        val out = ArrayList<Byte>()
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '%' && i + 2 < s.length) {
                val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (v != null) { out += v.toByte(); i += 3; continue }
            }
            if (ch == '+') out += ' '.code.toByte() else ch.toString().encodeToByteArray().forEach { out += it }
            i++
        }
        return out.toByteArray().decodeToString()
    }

    internal fun parseQuery(q: String): Map<String, List<String>> = q.split("&").filter { it.isNotEmpty() }
        .map { p -> decode(p.substringBefore('=')) to decode(p.substringAfter('=', "")) }
        .groupBy({ it.first }, { it.second })
}

/** A ChatGPT plan connection, saved encrypted on the phone (Keystore / Keychain). */
data class ChatGptConnection(
    val clientId: String,
    val hostId: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    val scopes: List<String>,
    val email: String?,
    val subject: String?,
) {
    /** False when you signed in but didn't allow REPULSE to use your plan. */
    val canUsePlan: Boolean get() = ChatGptAuth.PLAN_SCOPE in scopes

    /** Refresh a couple of minutes before the hour-long access token runs out. */
    fun needsRefresh(nowMs: Long): Boolean = nowMs >= expiresAtMs - 120_000

    fun toJson(): String = buildJsonObject {
        put("clientId", clientId); put("hostId", hostId); put("accessToken", accessToken); put("refreshToken", refreshToken)
        put("expiresAtMs", expiresAtMs); put("scopes", scopes.joinToString(" "))
        email?.let { put("email", it) }; subject?.let { put("subject", it) }
    }.toString()

    companion object {
        fun fromJson(text: String?): ChatGptConnection? = runCatching {
            val o = Json.parseToJsonElement(text!!).jsonObject
            fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
            ChatGptConnection(
                clientId = s("clientId")!!, hostId = s("hostId")!!, accessToken = s("accessToken")!!, refreshToken = s("refreshToken")!!,
                expiresAtMs = (o["expiresAtMs"] as JsonPrimitive).longOrNull!!, scopes = s("scopes").orEmpty().split(" ").filter { it.isNotBlank() },
                email = s("email"), subject = s("subject"),
            )
        }.getOrNull()
    }
}
