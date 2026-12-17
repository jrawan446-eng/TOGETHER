package com.example.data

import android.graphics.Bitmap
import android.util.Log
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
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "GeminiAiRepository"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

class GeminiAiRepository {

    private fun createChatModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "You are TOGETHER AI, a real-time collaborative assistant inside the TOGETHER communication app. " +
                        "You help individuals and groups brainstorm, translate, summarize notes, plan projects, and discover authorized videos to watch together. " +
                        "Keep responses concise, structured, helpful, and friendly."
                )
            }
        )

    private val primaryChatModel by lazy {
        createChatModel(PRIMARY_MODEL, ThinkingLevel.LOW)
    }

    private val fallbackChatModel by lazy {
        createChatModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL)
    }

    private val entertainmentSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "suggestions" to Schema.array(
                    description = "Curated list of 3 safe, authorized YouTube or open-cinema suggestions to watch together",
                    items = Schema.obj(
                        properties = mapOf(
                            "title" to Schema.string(description = "Title of the video, short film, or show"),
                            "category" to Schema.string(description = "Genre or category such as Comedy, Tech, Music, Documentary, Short Film"),
                            "whyTogether" to Schema.string(description = "One-sentence reason why this is fun to watch together"),
                            "youtubeQuery" to Schema.string(description = "Exact YouTube search query to find this video"),
                            "suggestedVideoId" to Schema.string(description = "Real well-known 11-char YouTube video ID if known, otherwise empty string")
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
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "You are TOGETHER's Entertainment Finder. Suggest 3 safe, legal, family-friendly YouTube videos, documentaries, comedy specials, or open-source short films (such as Blender Open Movies like Big Buck Bunny aqz-KE-bpKQ or Sintel eRsGyueVLvQ) for friends to co-watch."
                )
            }
        )

    private val primaryEntertainmentModel by lazy {
        createEntertainmentModel(PRIMARY_MODEL, ThinkingLevel.LOW)
    }

    private val fallbackEntertainmentModel by lazy {
        createEntertainmentModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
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
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun streamAssistantReply(
        prompt: String,
        historyTurns: List<SharedAiTurn>,
        attachedImage: Bitmap? = null,
        sharedContextExcerpt: String? = null,
        onPartialText: (String) -> Unit
    ): String {
        val historyContent: List<Content> = historyTurns.takeLast(12).map { turn ->
            content(role = if (turn.role == "model") "model" else "user") {
                text(turn.text)
            }
        }

        val fullPromptText = buildString {
            if (!sharedContextExcerpt.isNullOrBlank()) {
                append("Approved Conversation Context (shared with participant consent):\n")
                append(sharedContextExcerpt.take(1800))
                append("\n\n")
            }
            append(prompt)
        }

        val userContent = content("user") {
            if (attachedImage != null) {
                image(attachedImage)
            }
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

    suspend fun findEntertainment(query: String): List<EntertainmentSuggestion> {
        val jsonString = runWithFallback(primaryEntertainmentModel, fallbackEntertainmentModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(
                "Recommend 3 great videos or open-cinema titles to watch together for this request: $query"
            ).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }
        val root = JSONObject(jsonString)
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
