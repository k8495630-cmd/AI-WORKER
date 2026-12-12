package com.aiworker.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Google Gemini API (free tier). API key user khud Settings mein daalta hai,
 * APK mein koi key hardcode nahi hai.
 */
class GeminiClient(private val apiKey: String, private val model: String) {

    data class Turn(val role: String, val text: String) // role: "user" ya "model"

    suspend fun generate(system: String, turns: List<Turn>, json: Boolean = false): String =
        withContext(Dispatchers.IO) {
            val url = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/" +
                    URLEncoder.encode(model, "UTF-8") + ":generateContent"
            )
            val body = JSONObject().apply {
                put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                val contents = JSONArray()
                turns.forEach { t ->
                    contents.put(
                        JSONObject().put("role", t.role)
                            .put("parts", JSONArray().put(JSONObject().put("text", t.text)))
                    )
                }
                put("contents", contents)
                val cfg = JSONObject().put("temperature", 0.6)
                if (json) cfg.put("responseMimeType", "application/json")
                put("generationConfig", cfg)
            }
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20000
                readTimeout = 60000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("x-goog-api-key", apiKey)
            }
            try {
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                if (code !in 200..299) {
                    val msg = runCatching { JSONObject(text).getJSONObject("error").getString("message") }
                        .getOrDefault("HTTP $code")
                    throw IOException("AI error: $msg")
                }
                val root = JSONObject(text)
                val cands = root.optJSONArray("candidates")
                    ?: throw IOException("AI ne koi jawab nahi diya")
                val parts = cands.getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                buildString { for (i in 0 until parts.length()) append(parts.getJSONObject(i).optString("text")) }
            } finally {
                conn.disconnect()
            }
        }
}
