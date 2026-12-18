package com.example.data

import android.graphics.Bitmap
import android.util.Log
import com.example.core.KeystoreCryptoManager
import com.example.data.local.AppSettingsEntity
import com.example.model.EntertainmentSuggestion
import com.example.model.SharedAiTurn
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val TAG = "GeminiAiRepository"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

class AiNotConfiguredException(message: String) : IllegalStateException(message)

class GeminiAiRepository {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun ensureAiApprovedAndReady(settings: AppSettingsEntity?) {
        if (settings == null || !settings.aiEnabled || settings.aiProvider == "NONE") {
            throw AiNotConfiguredException(
                "AI is disabled by default for zero-cost protection. Enable an approved AI provider (Firebase AI Logic or your Gemini API key) in Settings -> AI & Zero-Cost Controls."
            )
        }
        if (settings.aiProvider == "GEMINI_API_KEY") {
            val apiKey = KeystoreCryptoManager.unsealWithKeystore(settings.customGeminiApiKeyEnc)
            if (apiKey.isBlank()) {
                throw AiNotConfiguredException(
                    "Gemini API key is missing. Add your Gemini API key in Settings -> AI & Zero-Cost Controls."
                )
            }
        }
    }

    private fun createChatModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
            systemInstruction = content {
                text(
                    "You are TOGETHER AI, a concise collaborative assistant integrated inside conversations. " +
                        "Help users summarize, translate, brainstorm, or plan cleanly."
                )
            }
        )

    private val primaryChatModel by lazy { createChatModel(PRIMARY_MODEL, ThinkingLevel.LOW) }
    private val fallbackChatModel by lazy { createChatModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL) }

    private val entertainmentSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "suggestions" to Schema.array(
                    description = "Curated list of 3 safe, authorized YouTube or open-cinema suggestions",
                    items = Schema.obj(
                        properties = mapOf(
                            "title" to Schema.string(description = "Title"),
                            "category" to Schema.string(description = "Category"),
                            "whyTogether" to Schema.string(description = "Why watch together"),
                            "youtubeQuery" to Schema.string(description = "YouTube search query"),
                            "suggestedVideoId" to Schema.string(description = "11-char YouTube ID if known")
                        )
                    )
                )
            )
        )
    }

    private fun createEntertainmentModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = entertainmentSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
            systemInstruction = content {
                text(
                    "Recommend 3 safe, family-friendly open-source short films or authorized YouTube videos for friends to watch together."
                )
            }
        )

    private val primaryEntertainmentModel by lazy { createEntertainmentModel(PRIMARY_MODEL, ThinkingLevel.LOW) }
    private val fallbackEntertainmentModel by lazy { createEntertainmentModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL) }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) return false
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun streamAssistantReply(
        settings: AppSettingsEntity?,
        prompt: String,
        historyTurns: List<SharedAiTurn> = emptyList(),
        attachedImage: Bitmap? = null,
        sharedContextExcerpt: String? = null,
        onPartialText: (String) -> Unit = {}
    ): String {
        ensureAiApprovedAndReady(settings)

        val fullPromptText = buildString {
            if (!sharedContextExcerpt.isNullOrBlank()) {
                append("Conversation Context (user-approved):\n")
                append(sharedContextExcerpt.take(1800))
                append("\n\n")
            }
            append(prompt)
        }

        if (settings?.aiProvider == "GEMINI_API_KEY") {
            val apiKey = KeystoreCryptoManager.unsealWithKeystore(settings.customGeminiApiKeyEnc)
            val reply = callGeminiRestWithUserKey(apiKey, fullPromptText)
            onPartialText(reply)
            return reply
        }

        val historyContent: List<Content> = historyTurns.takeLast(12).map { turn ->
            content(role = if (turn.role == "model") "model" else "user") {
                text(turn.text)
            }
        }
        val userContent = content("user") {
            if (attachedImage != null) image(attachedImage)
            text(fullPromptText)
        }

        return runWithFallback(primaryChatModel, fallbackChatModel) { model ->
            val buffer = StringBuilder()
            if (attachedImage == null && historyContent.isNotEmpty()) {
                val chat = model.startChat(history = historyContent)
                chat.sendMessageStream(fullPromptText).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        onPartialText(buffer.toString())
                    }
                }
            } else {
                model.generateContentStream(userContent).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        onPartialText(buffer.toString())
                    }
                }
            }
            buffer.toString()
        }
    }

    suspend fun findEntertainment(settings: AppSettingsEntity?, query: String): List<EntertainmentSuggestion> {
        ensureAiApprovedAndReady(settings)
        if (settings?.aiProvider == "GEMINI_API_KEY") {
            val apiKey = KeystoreCryptoManager.unsealWithKeystore(settings.customGeminiApiKeyEnc)
            val raw = callGeminiRestWithUserKey(
                apiKey,
                "Return JSON {\"suggestions\":[{\"title\",\"category\",\"whyTogether\",\"youtubeQuery\",\"suggestedVideoId\"}]} with 3 safe videos to watch together for: $query"
            )
            return parseSuggestionsJson(raw, query)
        }

        val jsonString = runWithFallback(primaryEntertainmentModel, fallbackEntertainmentModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(
                "Recommend 3 great videos or open-cinema titles to watch together for: $query"
            ).collect { chunk -> buffer.append(chunk.text.orEmpty()) }
            buffer.toString()
        }
        return parseSuggestionsJson(jsonString, query)
    }

    private suspend fun callGeminiRestWithUserKey(apiKey: String, prompt: String): String = withContext(Dispatchers.IO) {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$apiKey"
        val bodyObj = JSONObject().put(
            "contents",
            JSONArray().put(
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", prompt))
                )
            )
        )
        val req = Request.Builder()
            .url(url)
            .post(bodyObj.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Gemini API returned HTTP ${resp.code}: ${raw.take(180)}")
            }
            val json = JSONObject(raw)
            json.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Empty response from Gemini API.")
        }
    }

    private fun parseSuggestionsJson(raw: String, query: String): List<EntertainmentSuggestion> {
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val root = JSONObject(cleaned)
        val arr = root.getJSONArray("suggestions")
        return (0 until arr.length()).map { idx ->
            val item = arr.getJSONObject(idx)
            EntertainmentSuggestion(
                title = item.optString("title", "Watch Pick"),
                category = item.optString("category", "Video"),
                whyTogether = item.optString("whyTogether", "Great to experience together."),
                youtubeQuery = item.optString("youtubeQuery", query),
                suggestedVideoId = item.optString("suggestedVideoId", "").take(16)
            )
        }
    }
}
