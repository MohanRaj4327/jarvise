package com.jarvisassistant.domain.voice

/**
 * Pure-Kotlin wake-word detector supporting plain transcripts and Vosk JSON payloads.
 */
data class WakeWordDetection(
    val detected: Boolean,
    val transcript: String,
    val trailingCommand: String? = null,
)

class WakeWordMatcher(
    wakePhrase: String = "jarvis",
) {
    private val normalizedWake = wakePhrase.trim().lowercase()
    private val wakeRegex = Regex(
        """\b(?:hey\s+|ok(?:ay)?\s+)?${Regex.escape(normalizedWake)}\b[,:\s]*(.*)""",
        RegexOption.IGNORE_CASE,
    )
    private val voskTextRegex = Regex(""""(?:partial|text)"\s*:\s*"([^"]*)"""")

    fun extractTranscript(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.startsWith("{")) {
            val match = voskTextRegex.find(trimmed)
            if (match != null) {
                return match.groupValues[1].trim()
            }
        }
        return trimmed
    }

    fun evaluate(rawInput: String): WakeWordDetection {
        val transcript = extractTranscript(rawInput)
        if (transcript.isEmpty()) {
            return WakeWordDetection(detected = false, transcript = "")
        }
        val match = wakeRegex.find(transcript)
            ?: return WakeWordDetection(detected = false, transcript = transcript)
        val trailing = match.groupValues.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
        return WakeWordDetection(
            detected = true,
            transcript = transcript,
            trailingCommand = trailing,
        )
    }
}
