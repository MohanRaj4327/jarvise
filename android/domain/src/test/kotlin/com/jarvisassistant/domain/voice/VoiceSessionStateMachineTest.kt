package com.jarvisassistant.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSessionStateMachineTest {

    @Test
    fun `full continuous voice loop pauses wake mic during command and tts then resumes`() {
        val sm = VoiceSessionStateMachine()
        assertEquals(VoiceState.IDLE, sm.state)

        val (armedState, armEffects) = sm.armWakeWord()
        assertEquals(VoiceState.WAKE_WORD_LISTENING, armedState)
        assertTrue(VoiceEffect.START_WAKE_WORD_SERVICE in armEffects)

        // User says "Jarvis" -> pauses Vosk mic, speaks activation prompt
        val (actState, actEffects) = sm.onWakeWordDetected(hasTrailingCommand = false)
        assertEquals(VoiceState.ACTIVATING, actState)
        assertEquals(listOf(VoiceEffect.PAUSE_WAKE_WORD_MIC, VoiceEffect.SPEAK_ACTIVATION_PROMPT), actEffects)

        // Activation prompt completes -> starts command dictation
        val (listenState, listenEffects) = sm.onActivationPromptFinished()
        assertEquals(VoiceState.COMMAND_LISTENING, listenState)
        assertEquals(listOf(VoiceEffect.START_COMMAND_DICTATION), listenEffects)

        // User speaks command -> processing -> executing -> speaking -> resumes wake listening
        val (procState, _) = sm.onTranscriptReceived()
        assertEquals(VoiceState.PROCESSING, procState)
        assertEquals(VoiceState.EXECUTING, sm.onExecutionStarted())
        val (speakState, _) = sm.onSpeakingStarted()
        assertEquals(VoiceState.SPEAKING, speakState)

        val (resumedState, resumeEffects) = sm.onSpeakingFinished()
        assertEquals(VoiceState.WAKE_WORD_LISTENING, resumedState)
        assertEquals(listOf(VoiceEffect.RESUME_WAKE_WORD_MIC), resumeEffects)
    }

    @Test
    fun `prevents infinite restart loops and handles barge-in interruption`() {
        val sm = VoiceSessionStateMachine(maxConsecutiveErrors = 3)
        sm.armWakeWord()

        // Timeout returns cleanly to wake listening
        val (afterTimeout, timeoutEffects) = sm.onDictationTimeoutOrError(isTimeout = true)
        assertEquals(VoiceState.WAKE_WORD_LISTENING, afterTimeout)
        assertTrue(VoiceEffect.RESUME_WAKE_WORD_MIC in timeoutEffects)

        // Consecutive errors trip ERROR state instead of looping forever
        sm.onDictationTimeoutOrError(isTimeout = false)
        sm.onDictationTimeoutOrError(isTimeout = false)
        val (errState, errEffects) = sm.onDictationTimeoutOrError(isTimeout = false)
        assertEquals(VoiceState.ERROR, errState)
        assertTrue(VoiceEffect.STOP_COMMAND_DICTATION in errEffects)

        // Barge-in during speaking stops speech and starts command listening
        sm.onSpeakingStarted()
        val (bargeState, bargeEffects) = sm.onManualMicTapped()
        assertEquals(VoiceState.COMMAND_LISTENING, bargeState)
        assertTrue(VoiceEffect.STOP_SPEECH in bargeEffects)
        assertTrue(VoiceEffect.START_COMMAND_DICTATION in bargeEffects)
    }
}
