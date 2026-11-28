package com.jarvisassistant.domain.ai

import com.jarvisassistant.domain.model.TargetDevice
import java.util.UUID

/**
 * Deterministic on-device fallback NLU planner mirroring the Windows companion offline rules.
 * Used when the Windows/Gemini brain is offline or unpaired.
 */
class LocalIntentPlanner {

    private val appSynonyms = mapOf(
        "chrome" to "Google Chrome",
        "google chrome" to "Google Chrome",
        "notepad" to "Notepad",
        "calculator" to "Calculator",
        "calc" to "Calculator",
        "youtube" to "YouTube",
        "whatsapp" to "WhatsApp",
        "spotify" to "Spotify",
    )

    private val youtubeSearchRegex = Regex(
        """open\s+youtube\s+(?:on\s+(?:my\s+)?(?:pc|computer|windows|phone)\s+)?(?:and\s+)?search\s+(?:for\s+)?(.+)""",
        RegexOption.IGNORE_CASE,
    )

    private val clauseSplitter = Regex("""(?:\s+(?:and then|then|and)\s+|,\s*(?:and\s+)?|\.\s+)""", RegexOption.IGNORE_CASE)
    private val wakePrefixRegex = Regex("""^\s*jarvis[,:\s]+""", RegexOption.IGNORE_CASE)

    fun plan(
        rawText: String,
        conversationId: String,
        sourceDevice: TargetDevice = TargetDevice.ANDROID,
    ): AssistantQueryResponse {
        val cleaned = rawText.trim().replace(wakePrefixRegex, "").trim()
        val lower = cleaned.lowercase()

        val ytMatch = youtubeSearchRegex.find(cleaned)
        if (ytMatch != null) {
            val query = ytMatch.groupValues[1].trim().trimEnd('.')
            val step = PlannedStep(
                stepId = "step-${UUID.randomUUID().toString().take(8)}",
                targetDevice = TargetDevice.WINDOWS,
                action = "youtube_search",
                parameters = mapOf("query" to query),
                reason = "Open YouTube search results for '$query'.",
                status = StepExecutionState.PLANNED,
            )
            return AssistantQueryResponse(
                conversationId = conversationId,
                reply = "Planned YouTube search for '$query' on your Windows PC.",
                intent = "youtube_search",
                brainMode = BrainMode.OFFLINE_FALLBACK,
                steps = listOf(step),
            )
        }

        val clauses = cleaned.split(clauseSplitter).map { it.trim() }.filter { it.isNotEmpty() }
        val steps = mutableListOf<PlannedStep>()
        for (clause in clauses) {
            when (val result = parseClause(clause, sourceDevice)) {
                is ClauseResult.Clarify -> {
                    return AssistantQueryResponse(
                        conversationId = conversationId,
                        reply = result.question,
                        intent = result.intent,
                        brainMode = BrainMode.OFFLINE_FALLBACK,
                        needsClarification = true,
                        clarificationQuestion = result.question,
                    )
                }
                is ClauseResult.Step -> steps.add(result.step)
                ClauseResult.None -> Unit
            }
        }

        if (steps.isNotEmpty()) {
            val confirmations = steps.filter { it.requiresConfirmation }.map { step ->
                PendingConfirmationItem(
                    stepId = step.stepId,
                    targetDevice = step.targetDevice,
                    action = step.action,
                    title = "Confirm ${step.action.replace('_', ' ').replaceFirstChar { it.uppercase() }}",
                    description = step.reason.ifBlank { "Confirm ${step.action} on ${step.targetDevice.name.lowercase()}." },
                )
            }
            val intent = if (steps.size == 1) steps.first().action else "multi_step_command"
            val reply = if (confirmations.isNotEmpty()) {
                "Confirmation required before executing ${confirmations.first().action}."
            } else {
                "Planned ${steps.size} step(s) locally (${steps.joinToString(", ") { it.action }})."
            }
            return AssistantQueryResponse(
                conversationId = conversationId,
                reply = reply,
                intent = intent,
                brainMode = BrainMode.OFFLINE_FALLBACK,
                steps = steps,
                pendingConfirmations = confirmations,
            )
        }

        if ("connect" in lower && ("pc" in lower || "computer" in lower || "phone" in lower)) {
            return AssistantQueryResponse(
                conversationId = conversationId,
                reply = "Open Devices > Phone-to-PC Link and enter the 6-digit PIN shown on your Windows companion.",
                intent = "pair_devices",
                brainMode = BrainMode.OFFLINE_FALLBACK,
            )
        }

        return AssistantQueryResponse(
            conversationId = conversationId,
            reply = "Local NLU did not match a device action. Pair with Windows + Gemini for full natural-language understanding.",
            intent = "general_chat",
            brainMode = BrainMode.OFFLINE_FALLBACK,
        )
    }

    private fun parseClause(clause: String, sourceDevice: TargetDevice): ClauseResult {
        val lower = clause.lowercase().trim().trimEnd('.', '?', '!')
        val stepId = "step-${UUID.randomUUID().toString().take(8)}"

        return when {
            lower.contains("lock my computer") || lower.contains("lock pc") || lower.contains("lock my pc") -> {
                ClauseResult.Step(
                    PlannedStep(
                        stepId = stepId,
                        targetDevice = TargetDevice.WINDOWS,
                        action = "lock_workstation",
                        requiresConfirmation = true,
                        reason = "Lock the Windows workstation. You will need Windows credentials to unlock.",
                    )
                )
            }
            "do not disturb" in lower || Regex("""\bdnd\b""").containsMatchIn(lower) -> {
                val enabled = if ("off" in lower || "disable" in lower) "off" else "on"
                ClauseResult.Step(
                    PlannedStep(
                        stepId = stepId,
                        targetDevice = TargetDevice.ANDROID,
                        action = "set_dnd",
                        parameters = mapOf("enabled" to enabled),
                        reason = "Turn Do Not Disturb $enabled.",
                    )
                )
            }
            "timer" in lower -> {
                val mins = Regex("""(\d{1,3})\s*(?:-|\s)?min""").find(lower)?.groupValues?.getOrNull(1)
                if (mins == null) {
                    ClauseResult.Clarify("set_timer", "How many minutes should I set the timer for?")
                } else {
                    ClauseResult.Step(
                        PlannedStep(
                            stepId = stepId,
                            targetDevice = TargetDevice.ANDROID,
                            action = "set_timer",
                            parameters = mapOf("duration_minutes" to mins, "label" to "JARVIS Timer"),
                            reason = "Set a $mins-minute timer.",
                        )
                    )
                }
            }
            "calendar" in lower && ("open" in lower || "show" in lower || "launch" in lower) -> {
                ClauseResult.Step(
                    PlannedStep(
                        stepId = stepId,
                        targetDevice = TargetDevice.ANDROID,
                        action = "open_calendar",
                        reason = "Open Android Calendar.",
                    )
                )
            }
            "schedule" in lower || "agenda" in lower -> {
                ClauseResult.Step(
                    PlannedStep(
                        stepId = stepId,
                        targetDevice = TargetDevice.ANDROID,
                        action = "get_schedule",
                        parameters = mapOf("day" to "today"),
                        reason = "Read today's calendar schedule.",
                    )
                )
            }
            "flashlight" in lower || "torch" in lower -> {
                val state = if ("off" in lower || "disable" in lower) "off" else "on"
                ClauseResult.Step(
                    PlannedStep(
                        stepId = stepId,
                        targetDevice = TargetDevice.ANDROID,
                        action = "toggle_flashlight",
                        parameters = mapOf("state" to state),
                        reason = "Turn phone flashlight $state.",
                    )
                )
            }
            "study mode" in lower -> {
                val enabled = if ("off" in lower || "disable" in lower || "deactivate" in lower) "off" else "on"
                ClauseResult.Step(
                    PlannedStep(
                        stepId = stepId,
                        targetDevice = TargetDevice.ANDROID,
                        action = "set_study_mode",
                        parameters = mapOf("enabled" to enabled),
                        reason = "Set Study Mode $enabled.",
                    )
                )
            }
            lower.startsWith("call ") || " call " in lower -> {
                val contact = Regex("""call\s+(.+)$""").find(lower)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                if (contact.isEmpty() || contact in setOf("someone", "a contact", "contact")) {
                    ClauseResult.Clarify("call_contact", "Which contact would you like me to call?")
                } else {
                    ClauseResult.Step(
                        PlannedStep(
                            stepId = stepId,
                            targetDevice = TargetDevice.ANDROID,
                            action = "call_contact",
                            parameters = mapOf("contact" to contact),
                            requiresConfirmation = true,
                            reason = "Place a phone call to '$contact'.",
                        )
                    )
                }
            }
            "battery" in lower -> {
                ClauseResult.Step(
                    PlannedStep(
                        stepId = stepId,
                        targetDevice = TargetDevice.ANDROID,
                        action = "get_battery_info",
                        reason = "Read phone battery level and status.",
                    )
                )
            }
            "system info" in lower || "pc status" in lower -> {
                ClauseResult.Step(
                    PlannedStep(
                        stepId = stepId,
                        targetDevice = TargetDevice.WINDOWS,
                        action = "get_system_info",
                        reason = "Read Windows CPU and memory telemetry.",
                    )
                )
            }
            lower.startsWith("open ") || lower.startsWith("launch ") -> {
                val target = when {
                    listOf("on pc", "on my pc", "on computer", "on my computer", "on windows").any { it in lower } ->
                        TargetDevice.WINDOWS
                    listOf("on phone", "on my phone", "on android").any { it in lower } ->
                        TargetDevice.ANDROID
                    else -> sourceDevice
                }
                val app = lower
                    .replace(Regex("""^(?:open|launch)\s+"""), "")
                    .replace(Regex("""\s+on\s+(?:my\s+)?(?:pc|computer|windows|phone|android)$"""), "")
                    .trim()
                if (app.isEmpty() || app in setOf("app", "an app", "application")) {
                    ClauseResult.Clarify("open_app", "Which application should I open, and on your phone or PC?")
                } else {
                    val canonical = appSynonyms[app] ?: app.replaceFirstChar { it.uppercase() }
                    ClauseResult.Step(
                        PlannedStep(
                            stepId = stepId,
                            targetDevice = target,
                            action = "open_app",
                            parameters = mapOf("app_name" to canonical),
                            reason = "Open $canonical on ${target.name.lowercase()}.",
                        )
                    )
                }
            }
            else -> ClauseResult.None
        }
    }

    private sealed interface ClauseResult {
        data class Step(val step: PlannedStep) : ClauseResult
        data class Clarify(val intent: String, val question: String) : ClauseResult
        data object None : ClauseResult
    }
}
