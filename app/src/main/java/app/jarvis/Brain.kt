package app.jarvis

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val CLAUDE_MODEL = "claude-haiku-5-5"
private const val GEMINI_MODEL = "gemini-flash-latest"
private const val KEPT_MESSAGES = 12

/** The service answered and said no: a bad key, no credit, too many requests. */
class ApiError(message: String) : Exception(message)

/**
 * Answers as Jarvis straight from the device with the user's own API key, no PC needed. A key starting
 * "sk-ant-" goes to Claude, any other to Gemini. Blocking: call off the main thread.
 */
class Brain(context: Context) {
    private val ctx = context.applicationContext
    private val prefs = ctx.getSharedPreferences("jarvis_brain", Context.MODE_PRIVATE)

    var key: String
        get() = prefs.getString("key", "").orEmpty()
        set(value) = prefs.edit().putString("key", value.trim()).apply()

    /** A bridge, when set up, comes first. */
    val ready get() = key.isNotEmpty() && Config(ctx).bridgeUrl.isEmpty()

    fun chat(message: String, context: String, session: String): Reply {
        val system = ctx.assets.open("persona.md").bufferedReader().use { it.readText() }
        val past = synchronized(history) { history[session].orEmpty() }
        val now = "Context (information only): $context\n\nMessage: $message"
        val turns = past + ("user" to now)
        val raw = if (key.startsWith("sk-ant-")) claude(system, turns) else gemini(system, turns)
        synchronized(history) {
            history[session] = (past + ("user" to message) + ("assistant" to raw)).takeLast(KEPT_MESSAGES)
        }
        return parse(raw)
    }

    private fun claude(system: String, turns: List<Pair<String, String>>): String {
        val messages = JSONArray()
        turns.forEach { (role, text) -> messages.put(JSONObject().put("role", role).put("content", text)) }
        val body = JSONObject().put("model", CLAUDE_MODEL).put("max_tokens", 2000).put("system", system).put("messages", messages)
        val o = post("https://api.anthropic.com/v1/messages", body, mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"))
        val blocks = o.getJSONArray("content")
        return (0 until blocks.length()).joinToString("") { blocks.getJSONObject(it).optString("text") }
    }

    private fun gemini(system: String, turns: List<Pair<String, String>>): String {
        fun parts(text: String) = JSONArray().put(JSONObject().put("text", text))
        val contents = JSONArray()
        turns.forEach { (role, text) ->
            contents.put(JSONObject().put("role", if (role == "user") "user" else "model").put("parts", parts(text)))
        }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", parts(system)))
            .put("contents", contents)
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
        val o = post("https://generativelanguage.googleapis.com/v1beta/models/$GEMINI_MODEL:generateContent", body, mapOf("x-goog-api-key" to key))
        val out = o.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?: throw ApiError("Gemini gave no answer to that, sir.")
        return (0 until out.length()).joinToString("") { out.getJSONObject(it).optString("text") }
    }

    private fun post(url: String, body: JSONObject, headers: Map<String, String>): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 10_000
            c.readTimeout = 60_000
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            headers.forEach(c::setRequestProperty)
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode != 200) {
                val why = runCatching {
                    JSONObject(c.errorStream.bufferedReader().readText()).getJSONObject("error").getString("message")
                }.getOrDefault("")
                throw ApiError("The API refused, sir (${c.responseCode}). $why".trim())
            }
            return JSONObject(c.inputStream.bufferedReader().readText())
        } finally {
            c.disconnect()
        }
    }

    /** Bare JSON is asked for; prose around it is tolerated, and plain prose is still a reply. */
    private fun parse(raw: String): Reply {
        val o = runCatching { JSONObject(raw.substring(raw.indexOf('{'), raw.lastIndexOf('}') + 1)) }.getOrNull()
            ?: return Reply("normal", raw.trim(), emptyList())
        val actions = runCatching { Bridge("").actions(o.optJSONArray("actions")) }.getOrDefault(emptyList())
        return Reply(o.optString("tone", "normal"), o.optString("text"), actions)
    }

    companion object {
        /** What was said in each session, while the app's process lives. */
        private val history = HashMap<String, List<Pair<String, String>>>()

        fun looksLikeKey(s: String) = !s.contains(' ') && s.length > 30 && (s.startsWith("sk-ant-") || s.startsWith("AIza") || s.startsWith("AQ."))
    }
}
