package app.repulse.core.ai

import app.repulse.core.model.ExerciseKind
import app.repulse.core.model.WeightUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiChatTest {
    // 2026-11-24 12:00 UTC, a Tuesday.
    private val now = 1_795_521_600_000L
    private val day = 86_400_000L

    private fun workout(id: String, daysAgo: Int, title: String, exercise: String) = AiWorkout(
        id = id, title = title, startedAtMs = now - daysAgo * day, activeSeconds = 1800, activeKcal = 210, kcalMeasured = true,
        avgHr = 120, maxHr = 150, meters = 0.0,
        sets = listOf(
            AiSet(exercise, ExerciseKind.ROD_MACHINE, listOf("Chest"), 12, "L 50 · R 50 lb nominal", null, null, null),
            AiSet(exercise, ExerciseKind.ROD_MACHINE, listOf("Chest"), 10, "L 60 · R 60 lb nominal", null, null, null),
        ),
    )

    private val snapshot = AiSnapshot(
        nowMs = now, utcOffsetSec = 0, platform = "Android", goal = "Build muscle", unit = WeightUnit.LB, bodyWeightKg = 80.0,
        workouts = listOf(workout("w1", 1, "Full body", "Chest press"), workout("w2", 20, "Legs", "Squat")),
        bests = emptyList(),
    )

    @Test fun datesAreLocalCalendarDays() {
        assertEquals("Tue 24 Nov 2026", Dates.label(now, 0))
        assertEquals("2026-11-24", Dates.iso(now, 0))
        assertEquals("Wed 25 Nov 2026", Dates.label(now, 13 * 3600))
        assertEquals(Dates.day(now, 0), Dates.parseIso("2026-11-24"))
        assertEquals("Thu 1 Jan 1970", Dates.label(0, 0))
        assertEquals("Thu 29 Feb 2024", Dates.label(Dates.daysFromYmd(2024, 2, 29) * day, 0))
    }

    @Test fun summaryHasThisWeekAndRecentWorkouts() {
        val text = AiContext.summary(snapshot)
        assertTrue(text, text.contains("Goal: Build muscle"))
        assertTrue(text, text.contains("Body weight: 176.4 lb"))
        assertTrue(text, text.contains("- Workouts: 1 (target 4 a week)"))
        assertTrue(text, text.contains("Sets per muscle: Chest 2"))
        assertTrue(text, text.contains("Mon 23 Nov 2026 12:00 | Full body | 30 min | 210 kcal (watch)"))
    }

    @Test fun toolsFilterAndDetail() {
        val legs = AiContext.runTool("list_workouts", mapOf("contains" to "squat"), snapshot)
        assertTrue(legs, legs.startsWith("1 workouts") && legs.contains("Legs"))
        val range = AiContext.runTool("list_workouts", mapOf("from" to "2026-11-20", "to" to "2026-11-24"), snapshot)
        assertTrue(range, range.contains("Full body") && !range.contains("Legs"))
        val detail = AiContext.runTool("get_workout", mapOf("id" to "w1"), snapshot)
        assertTrue(detail, detail.contains("set 2: 10 reps, L 60 · R 60 lb nominal"))
        val history = AiContext.runTool("exercise_history", mapOf("exercise" to "chest"), snapshot)
        assertTrue(history, history.contains("Chest press: 12 reps"))
    }

    @Test fun geminiToolCallThenAnswer() {
        val chat = AiChat(AiProvider.GEMINI, "gemini-test-flash", "KEY")
        val first = chat.ask("How was my chest press?", snapshot)
        assertTrue(first.url.endsWith("/models/gemini-test-flash:generateContent"))
        assertEquals("KEY", first.headers["x-goog-api-key"])
        val body = Json.parseToJsonElement(first.body!!).jsonObject
        assertTrue(body["systemInstruction"].toString().contains("Full body"))

        val call = """{"candidates":[{"content":{"role":"model","parts":[{"functionCall":{"name":"exercise_history","args":{"exercise":"chest"}},"thoughtSignature":"SIG"}]}}]}"""
        val step = chat.receive(200, call, snapshot)
        assertTrue(step is AiStep.Send)
        val next = Json.parseToJsonElement((step as AiStep.Send).request.body!!).jsonObject["contents"]!!.jsonArray
        assertEquals(3, next.size)
        assertTrue("signature kept", next[1].toString().contains("SIG"))
        assertTrue(next[2].toString().contains("Chest press: 12 reps"))

        val answer = chat.receive(200, """{"candidates":[{"content":{"role":"model","parts":[{"text":"thinking","thought":true},{"text":"Up 10 lb a side."}]}}]}""", snapshot)
        assertEquals(AiStep.Reply("Up 10 lb a side."), answer)
        assertEquals(listOf(true, false), chat.messages.map { it.fromUser })
    }

    @Test fun openAiToolCallThenAnswer() {
        val chat = AiChat(AiProvider.OPENAI, "gpt-test-mini", "KEY")
        val first = chat.ask("What did I do last?", snapshot)
        assertEquals("Bearer KEY", first.headers["Authorization"])
        val call = """{"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[{"id":"c1","type":"function","function":{"name":"get_workout","arguments":"{\"id\":\"w1\"}"}}]}}]}"""
        val step = chat.receive(200, call, snapshot) as AiStep.Send
        val messages = Json.parseToJsonElement(step.request.body!!).jsonObject["messages"]!!.jsonArray
        assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("tool", messages[3].jsonObject["role"]!!.jsonPrimitive.content)
        assertTrue(messages[3].toString().contains("set 1: 12 reps"))
        assertTrue("null content dropped", !messages[2].toString().contains("null"))
        assertEquals(AiStep.Reply("Full body."), chat.receive(200, """{"choices":[{"message":{"role":"assistant","content":"Full body."}}]}""", snapshot))
    }

    @Test fun errorsForgetTheQuestionAndExplain() {
        val chat = AiChat(AiProvider.GEMINI, "m", "bad")
        chat.ask("Hi", snapshot)
        val step = chat.receive(400, """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key."}}""", snapshot)
        assertTrue((step as AiStep.Failed).message.startsWith("Gemini didn't accept your API key"))
        val again = Json.parseToJsonElement(chat.ask("Hi again", snapshot).body!!).jsonObject["contents"]!!.jsonArray
        assertEquals(1, again.size)
        assertEquals(listOf("Hi", step.message, "Hi again"), chat.messages.map { it.text })
    }

    @Test fun modelListPrefersEverydayModels() {
        val gemini = """{"models":[
            {"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]},
            {"name":"models/gemini-3.6-flash","supportedGenerationMethods":["generateContent"]},
            {"name":"models/gemini-3.6-flash-lite","supportedGenerationMethods":["generateContent"]},
            {"name":"models/gemini-3.1-pro-preview","supportedGenerationMethods":["generateContent"]},
            {"name":"models/gemini-embedding-001","supportedGenerationMethods":["embedContent"]},
            {"name":"models/gemini-2.5-flash-preview-tts","supportedGenerationMethods":["generateContent"]}]}"""
        val list = AiModels.parse(AiProvider.GEMINI, 200, gemini)!!
        assertEquals("gemini-3.6-flash", AiModels.pick(AiProvider.GEMINI, list))
        assertTrue("gemini-embedding-001" !in list && "gemini-2.5-flash-preview-tts" !in list)

        val openAi = """{"data":[{"id":"gpt-5-mini"},{"id":"gpt-5.4-mini"},{"id":"gpt-5.4"},{"id":"gpt-5.4-mini-2026-03-01"},{"id":"gpt-realtime"},{"id":"text-embedding-3-small"}]}"""
        val o = AiModels.parse(AiProvider.OPENAI, 200, openAi)!!
        assertEquals("gpt-5.4-mini", AiModels.pick(AiProvider.OPENAI, o))
        assertEquals(null, AiModels.parse(AiProvider.OPENAI, 401, "{}"))
    }
}
