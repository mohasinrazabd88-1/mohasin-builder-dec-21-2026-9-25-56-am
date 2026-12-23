package com.example.data.remote

import com.example.data.local.SecurePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class GeminiFixProposal(
    val filePath: String,
    val summaryBn: String,
    val errorCauseBn: String,
    val fixedContent: String
)

class GeminiFixService(
    private val securePrefs: SecurePreferences,
    private val gitHubClient: GitHubClient
) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun analyzeAndProposeFix(
        owner: String,
        repo: String,
        branch: String,
        buildLog: String
    ): Result<GeminiFixProposal> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = securePrefs.getGeminiApiKey()
            if (apiKey.isBlank()) {
                throw IOException("Gemini API key is missing. Add your API key in Settings.")
            }

            // 1. Grab repository file paths so Gemini picks an exact real path
            val repoPaths = gitHubClient.listRepoFiles(owner, repo, branch)
                .getOrDefault(emptyList())
                .map { it.path }
                .take(150)

            val trimmedLog = if (buildLog.length > 14_000) buildLog.takeLast(14_000) else buildLog
            val model = securePrefs.getGeminiModel()

            // 2. Ask Gemini to diagnose and identify the single most likely file to fix
            val diagnosePrompt = """
You are an expert Android Gradle build engineer.
Analyze this GitHub Actions Gradle build failure log and the list of repository files.
Identify the SINGLE file that most likely needs to be changed to fix the build error.

Repository files:
${repoPaths.joinToString("\n")}

Build failure log (tail):
```
$trimmedLog
```

Respond ONLY with strict JSON (no markdown fences) with these exact keys:
{
  "filePath": "exact relative path from the list above",
  "errorCause": "short English explanation of what caused the error (1-2 sentences)"
}
""".trimIndent()

            val diagJsonText = callGemini(apiKey, model, diagnosePrompt, jsonMode = true)
            val diagObj = JSONObject(stripCodeFences(diagJsonText))
            val targetPath = diagObj.optString("filePath").trim()
            val errorCause = diagObj.optString("errorCause")
                .ifBlank { diagObj.optString("errorCauseBn") }
                .ifBlank { "Build error detected in log output." }

            if (targetPath.isBlank()) {
                throw IOException("Gemini could not identify the file causing the error.")
            }

            // 3. Fetch the exact current content of that file from GitHub
            val originalContent = gitHubClient.getFileContent(owner, repo, targetPath, branch)
                .getOrElse {
                    throw IOException("Failed to read file ($targetPath): ${it.message}")
                }.first

            // 4. Ask Gemini to produce the complete fixed file content
            val fixPrompt = """
You are an expert Android Gradle & Kotlin build engineer.
Fix the build error in the file below based on the GitHub Actions failure log.

Error cause: $errorCause
File path: $targetPath

Current file content:
```
$originalContent
```

Build failure log (tail):
```
$trimmedLog
```

Respond ONLY with strict JSON (no markdown fences) with these exact keys:
{
  "summary": "short English summary of the exact fix applied (1-2 sentences)",
  "fixedContent": "the COMPLETE corrected file content (ready to replace the file verbatim)"
}
""".trimIndent()

            val fixJsonText = callGemini(apiKey, model, fixPrompt, jsonMode = true)
            val fixObj = JSONObject(stripCodeFences(fixJsonText))
            val fixedContent = fixObj.optString("fixedContent")
            val summary = fixObj.optString("summary")
                .ifBlank { fixObj.optString("summaryBn") }
                .ifBlank { "Updated $targetPath to resolve the build failure." }

            if (fixedContent.isBlank()) {
                throw IOException("Gemini could not generate the corrected code.")
            }

            GeminiFixProposal(
                filePath = targetPath,
                summaryBn = summary,
                errorCauseBn = errorCause,
                fixedContent = fixedContent
            )
        }
    }

    private fun callGemini(
        apiKey: String,
        model: String,
        prompt: String,
        jsonMode: Boolean
    ): String {
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            if (jsonMode) {
                put(
                    "generationConfig",
                    JSONObject().apply {
                        put("responseMimeType", "application/json")
                        put("temperature", 0.2)
                    }
                )
            }
        }

        val req = Request.Builder()
            .url(endpoint)
            .header("x-goog-api-key", apiKey)
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val hint = when (resp.code) {
                    400, 403 -> "Invalid Gemini API key or missing permission."
                    429 -> "Gemini API rate limit reached. Please retry shortly."
                    else -> "Gemini API error (HTTP ${resp.code})"
                }
                throw IOException(hint)
            }
            val root = JSONObject(body)
            val candidates = root.optJSONArray("candidates")
                ?: throw IOException("No response received from Gemini.")
            val first = candidates.optJSONObject(0)
                ?: throw IOException("Empty response from Gemini.")
            val parts = first.optJSONObject("content")?.optJSONArray("parts")
                ?: throw IOException("Could not parse Gemini response.")
            return parts.optJSONObject(0)?.optString("text").orEmpty()
        }
    }

    private fun stripCodeFences(raw: String): String {
        var text = raw.trim()
        if (text.startsWith("```json")) text = text.removePrefix("```json")
        else if (text.startsWith("```")) text = text.removePrefix("```")
        if (text.endsWith("```")) text = text.removeSuffix("```")
        return text.trim()
    }
}
