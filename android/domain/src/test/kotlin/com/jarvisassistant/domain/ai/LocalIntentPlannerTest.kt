package com.jarvisassistant.domain.ai

import com.jarvisassistant.domain.model.TargetDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalIntentPlannerTest {

    private val planner = LocalIntentPlanner()

    @Test
    fun `parses youtube search and multi-device commands`() {
        val yt = planner.plan("Jarvis, open YouTube and search for Hukum by Anirudh", "conv-1")
        assertEquals("youtube_search", yt.intent)
        assertEquals(TargetDevice.WINDOWS, yt.steps.single().targetDevice)
        assertEquals("Hukum by Anirudh", yt.steps.single().parameters["query"])

        val multi = planner.plan(
            "Jarvis, turn on my phone flashlight and open Chrome on my PC",
            "conv-1",
        )
        assertEquals("multi_step_command", multi.intent)
        assertEquals(2, multi.steps.size)
        assertEquals("toggle_flashlight", multi.steps[0].action)
        assertEquals(TargetDevice.ANDROID, multi.steps[0].targetDevice)
        assertEquals("open_app", multi.steps[1].action)
        assertEquals(TargetDevice.WINDOWS, multi.steps[1].targetDevice)
    }

    @Test
    fun `requests clarification for ambiguous open or call`() {
        val call = planner.plan("Jarvis, call someone", "conv-2")
        assertTrue(call.needsClarification)
        assertTrue(call.steps.isEmpty())

        val open = planner.plan("open an app", "conv-2")
        assertTrue(open.needsClarification)
    }
}
