package com.example.data

import com.google.firebase.ai.type.ThinkingLevel

data class PlannerConfig(
    val enabled: Boolean,
    val modelName: String,
    val fallbackModelName: String,
    val thinkingLevel: ThinkingLevel,
    val systemPrompt: String
)

/**
 * Abstraction for Qaza planner model & prompt configuration so Firebase Remote Config
 * can be plugged in later without changing ViewModels or UI.
 */
interface PlannerConfigProvider {
    fun currentConfig(): PlannerConfig
}

class DefaultPlannerConfigProvider : PlannerConfigProvider {
    override fun currentConfig(): PlannerConfig = PlannerConfig(
        enabled = true,
        modelName = "gemini-4-hydrogen",
        fallbackModelName = "gemini-3.5-flash-lite",
        thinkingLevel = ThinkingLevel.HIGH,
        systemPrompt = """
            You are a warm, practical Islamic prayer consistency and Qaza makeup planner.
            Analyze the user's current Qaza backlog and 30-day prayer completion patterns.
            Provide a calm, realistic, step-by-step makeup schedule with:
            1. A concise weekly target per prayer (prioritizing ease and consistency).
            2. Practical anchor times (e.g., adding 1 Qaza right after each fard prayer).
            3. Targeted tips for the specific prayer(s) they miss most often.
            4. Estimated completion horizon in weeks or months.
            Keep tone compassionate, encouraging, and well-structured with clean plain text sections.
        """.trimIndent()
    )
}
