package com.jarvisassistant.domain.voice

/**
 * Explicit 9-state lifecycle for continuous hands-free voice conversation.
 */
enum class VoiceState {
    IDLE,
    WAKE_WORD_LISTENING,
    ACTIVATING,
    COMMAND_LISTENING,
    PROCESSING,
    EXECUTING,
    SPEAKING,
    RESUMING_LISTENING,
    ERROR,
}

enum class VoiceEffect {
    NONE,
    START_WAKE_WORD_SERVICE,
    RESUME_WAKE_WORD_MIC,
    PAUSE_WAKE_WORD_MIC,
    STOP_WAKE_WORD_SERVICE,
    SPEAK_ACTIVATION_PROMPT,
    START_COMMAND_DICTATION,
    STOP_COMMAND_DICTATION,
    STOP_SPEECH,
}

/**
 * Pure-Kotlin voice conversation state machine guaranteeing single microphone ownership,
 * automatic return to wake-word listening after TTS, and bounded error recovery.
 */
class VoiceSessionStateMachine(
    private val maxConsecutiveErrors: Int = 3,
) {
    var state: VoiceState = VoiceState.IDLE
        private set

    var wakeWordArmed: Boolean = false
        private set

    var voskAvailable: Boolean = true
        private set

    private var consecutiveErrors: Int = 0

    fun setVoskAvailability(available: Boolean) {
        voskAvailable = available
    }

    fun armWakeWord(): Pair<VoiceState, List<VoiceEffect>> {
        wakeWordArmed = true
        consecutiveErrors = 0
        state = VoiceState.WAKE_WORD_LISTENING
        return state to listOf(VoiceEffect.START_WAKE_WORD_SERVICE)
    }

    fun disarmWakeWord(): Pair<VoiceState, List<VoiceEffect>> {
        wakeWordArmed = false
        consecutiveErrors = 0
        state = VoiceState.IDLE
        return state to listOf(
            VoiceEffect.STOP_COMMAND_DICTATION,
            VoiceEffect.STOP_SPEECH,
            VoiceEffect.STOP_WAKE_WORD_SERVICE,
        )
    }

    fun onManualMicTapped(): Pair<VoiceState, List<VoiceEffect>> {
        consecutiveErrors = 0
        return when (state) {
            VoiceState.COMMAND_LISTENING, VoiceState.ACTIVATING -> {
                if (wakeWordArmed && voskAvailable) {
                    state = VoiceState.WAKE_WORD_LISTENING
                    state to listOf(VoiceEffect.STOP_COMMAND_DICTATION, VoiceEffect.RESUME_WAKE_WORD_MIC)
                } else {
                    state = VoiceState.IDLE
                    state to listOf(VoiceEffect.STOP_COMMAND_DICTATION)
                }
            }
            VoiceState.SPEAKING -> {
                // Barge-in interruption: stop TTS, keep Vosk paused, open command dictation.
                state = VoiceState.COMMAND_LISTENING
                state to listOf(
                    VoiceEffect.STOP_SPEECH,
                    VoiceEffect.PAUSE_WAKE_WORD_MIC,
                    VoiceEffect.START_COMMAND_DICTATION,
                )
            }
            else -> {
                state = VoiceState.COMMAND_LISTENING
                val effects = buildList {
                    if (wakeWordArmed) add(VoiceEffect.PAUSE_WAKE_WORD_MIC)
                    add(VoiceEffect.START_COMMAND_DICTATION)
                }
                state to effects
            }
        }
    }

    fun onWakeWordDetected(hasTrailingCommand: Boolean): Pair<VoiceState, List<VoiceEffect>> {
        consecutiveErrors = 0
        if (hasTrailingCommand) {
            state = VoiceState.PROCESSING
            return state to listOf(VoiceEffect.PAUSE_WAKE_WORD_MIC)
        }
        state = VoiceState.ACTIVATING
        return state to listOf(
            VoiceEffect.PAUSE_WAKE_WORD_MIC,
            VoiceEffect.SPEAK_ACTIVATION_PROMPT,
        )
    }

    fun onActivationPromptFinished(): Pair<VoiceState, List<VoiceEffect>> {
        if (state != VoiceState.ACTIVATING) {
            return state to emptyList()
        }
        state = VoiceState.COMMAND_LISTENING
        return state to listOf(VoiceEffect.START_COMMAND_DICTATION)
    }

    fun onTranscriptReceived(): Pair<VoiceState, List<VoiceEffect>> {
        consecutiveErrors = 0
        state = VoiceState.PROCESSING
        return state to emptyList()
    }

    fun onExecutionStarted(): VoiceState {
        state = VoiceState.EXECUTING
        return state
    }

    fun onSpeakingStarted(): Pair<VoiceState, List<VoiceEffect>> {
        state = VoiceState.SPEAKING
        val effects = if (wakeWordArmed) listOf(VoiceEffect.PAUSE_WAKE_WORD_MIC) else emptyList()
        return state to effects
    }

    fun onSpeakingFinished(): Pair<VoiceState, List<VoiceEffect>> {
        return finishTurnAndResume()
    }

    fun onDictationTimeoutOrError(isTimeout: Boolean): Pair<VoiceState, List<VoiceEffect>> {
        if (isTimeout) {
            // Timeout is normal silence: return cleanly to wake listening without counting as a crash.
            return finishTurnAndResume()
        }
        consecutiveErrors += 1
        if (consecutiveErrors >= maxConsecutiveErrors) {
            state = VoiceState.ERROR
            return state to listOf(VoiceEffect.STOP_COMMAND_DICTATION)
        }
        return finishTurnAndResume()
    }

    fun cancelAll(): Pair<VoiceState, List<VoiceEffect>> {
        consecutiveErrors = 0
        return if (wakeWordArmed && voskAvailable) {
            state = VoiceState.WAKE_WORD_LISTENING
            state to listOf(
                VoiceEffect.STOP_COMMAND_DICTATION,
                VoiceEffect.STOP_SPEECH,
                VoiceEffect.RESUME_WAKE_WORD_MIC,
            )
        } else {
            state = VoiceState.IDLE
            state to listOf(VoiceEffect.STOP_COMMAND_DICTATION, VoiceEffect.STOP_SPEECH)
        }
    }

    private fun finishTurnAndResume(): Pair<VoiceState, List<VoiceEffect>> {
        if (wakeWordArmed && voskAvailable) {
            state = VoiceState.RESUMING_LISTENING
            state = VoiceState.WAKE_WORD_LISTENING
            return state to listOf(VoiceEffect.RESUME_WAKE_WORD_MIC)
        }
        state = VoiceState.IDLE
        return state to emptyList()
    }
}
