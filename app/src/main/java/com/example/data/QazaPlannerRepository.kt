package com.example.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

private const val TAG = "QazaPlannerRepo"
private const val PRIMARY_TIMEOUT_MS = 45_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

class QazaPlannerRepository(
    private val configProvider: PlannerConfigProvider = DefaultPlannerConfigProvider()
) {
    private val config get() = configProvider.currentConfig()

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = content { text(config.systemPrompt) },
            // Do NOT set maxOutputTokens on reasoning-mode calls so thinking tokens aren't truncated.
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryModel by lazy {
        createModel(config.modelName, config.thinkingLevel)
    }

    private val fallbackModel by lazy {
        val fallbackLevel = if (config.fallbackModelName.contains("flash-lite")) {
            ThinkingLevel.MINIMAL
        } else {
            ThinkingLevel.LOW
        }
        createModel(config.fallbackModelName, fallbackLevel)
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_STATUS.containsMatchIn(msg) || TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    fun streamPlan(
        backlog: Map<Prayer, Int>,
        missedLast30Days: Map<Prayer, Int>,
        completionRatePercent: Int,
        dailyMinutesAvailable: Int
    ): Flow<PlannerUiState> = flow {
        if (!config.enabled) {
            emit(PlannerUiState.Error("The Qaza planner is currently disabled."))
            return@flow
        }
        emit(PlannerUiState.Loading)

        val prompt = buildString {
            appendLine("Create a personalized Qaza makeup and daily prayer consistency plan.")
            appendLine()
            appendLine("Current Qaza backlog:")
            Prayer.entries.forEach { p ->
                appendLine("- ${p.displayName}: ${backlog[p] ?: 0} remaining")
            }
            appendLine()
            appendLine("Last 30 days missed/late-unlogged breakdown:")
            Prayer.entries.forEach { p ->
                appendLine("- ${p.displayName}: ${missedLast30Days[p] ?: 0} missed")
            }
            appendLine("30-day completion rate: $completionRatePercent%")
            appendLine("Preferred extra time per day for Qaza prayers: ~$dailyMinutesAvailable minutes")
        }

        suspend fun collectFrom(model: GenerativeModel): String {
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    emit(PlannerUiState.Streaming(buffer.toString()))
                }
            }
            return buffer.toString()
        }

        try {
            val fullText = try {
                withTimeout(PRIMARY_TIMEOUT_MS) { collectFrom(primaryModel) }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Primary model timed out; trying fallback.", e)
                withTimeout(FALLBACK_TIMEOUT_MS) { collectFrom(fallbackModel) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isTransientFailure(e)) throw e
                Log.w(TAG, "Primary model hit transient error; trying fallback.", e)
                withTimeout(FALLBACK_TIMEOUT_MS) { collectFrom(fallbackModel) }
            }

            if (fullText.isNotBlank()) {
                emit(PlannerUiState.Success(fullText))
            } else {
                emit(PlannerUiState.Error("The planner returned an empty response. Please try again."))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Planner timed out on fallback attempt", e)
            emit(PlannerUiState.Error("Planning timed out. Please check your connection and try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Planner generation failed", e)
            emit(PlannerUiState.Error(e.localizedMessage ?: "Unable to generate a Qaza plan right now."))
        }
    }
}
