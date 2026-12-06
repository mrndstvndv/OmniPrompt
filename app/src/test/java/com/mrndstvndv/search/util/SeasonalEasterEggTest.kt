package com.mrndstvndv.search.util

import androidx.compose.ui.geometry.Offset
import com.mrndstvndv.search.ui.components.SnowSimulationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

class SeasonalEasterEggTest {
    @Test
    fun isDecember_returnsTrueOnlyForDecember() {
        for (month in Calendar.JANUARY..Calendar.DECEMBER) {
            val cal = GregorianCalendar(2026, month, 15)
            assertEquals(month == Calendar.DECEMBER, SeasonalEasterEgg.isDecember(cal))
        }
    }

    @Test
    fun currentYear_returnsCalendarYear() {
        val cal = GregorianCalendar(2026, Calendar.DECEMBER, 6)
        assertEquals(2026, SeasonalEasterEgg.currentYear(cal))
    }

    @Test
    fun snowSimulation_typingShakesOffSnowAndThawsFrost() {
        val state = SnowSimulationState(seed = 42)
        val initialRidge = state.ridgeMaxHeightDp()
        val initialFrost = state.frostIntensity

        assertTrue("Initial snow ridge should be visible", initialRidge > 1.5f)
        assertTrue("Initial frost should be visible", initialFrost > 0.5f)

        var text = ""
        for (ch in "ballers. snowtest") {
            val next = text + ch
            state.onQueryChanged(text, next)
            text = next
            state.step(dtSeconds = 0.04f, viewportWidthPx = 1080f, viewportHeightPx = 2400f, density = 3f)
        }

        assertTrue(
            "Snow ridge should shrink after typing",
            state.ridgeMaxHeightDp() < initialRidge * 0.4f,
        )
        assertTrue(
            "Frost should thaw after typing",
            state.frostIntensity < initialFrost * 0.5f,
        )
        assertTrue(
            "Typing should spawn active burst particles",
            state.burstParticles.any { it.active },
        )

        state.resetForFreshOpen()
        assertTrue("Reset should restore ridge", state.ridgeMaxHeightDp() > 1.5f)
        assertTrue("Reset should restore frost", state.frostIntensity > 0.5f)
        assertFalse("Reset should clear burst particles", state.burstParticles.any { it.active })
    }

    @Test
    fun santaFlyby_probabilityAndLifecycle() {
        assertFalse(SeasonalEasterEgg.shouldTriggerSantaFlyby(chance = 0f))
        assertTrue(SeasonalEasterEgg.shouldTriggerSantaFlyby(chance = 1f))

        val state = SnowSimulationState(seed = 7)
        assertFalse(state.santaActive)

        state.resetForFreshOpen(triggerSanta = true)
        assertTrue(state.santaActive)

        // Advance past start delay and into mid-flight so sparkles spawn
        repeat(40) {
            state.step(dtSeconds = 0.05f, viewportWidthPx = 1080f, viewportHeightPx = 2400f, density = 3f)
        }
        assertTrue("Santa should remain active mid-flight", state.santaActive)
        assertTrue("Santa runners should emit stardust sparkles", state.santaSparkles.any { it.active })
        assertTrue("Hit test at Santa center should succeed", state.hitTestSanta(state.santaBoundsPx.center))
        assertFalse("Hit test far away should fail", state.hitTestSanta(Offset(0f, 2300f)))

        // Advance well past flight duration + sparkle fade
        repeat(200) {
            state.step(dtSeconds = 0.05f, viewportWidthPx = 1080f, viewportHeightPx = 2400f, density = 3f)
        }
        assertFalse("Santa flyby should finish cleanly after exiting screen", state.santaActive)

        // Verify left-to-right and right-to-left horizontal travel directions
        state.triggerSantaFlyby(fromRight = false)
        assertTrue(state.computeSantaLeftPx(0f, 1080f, 594f, 3f) < 0f)
        assertTrue(state.computeSantaLeftPx(1f, 1080f, 594f, 3f) > 1080f)

        state.triggerSantaFlyby(fromRight = true)
        assertEquals(1080f, state.computeSantaLeftPx(0f, 1080f, 594f, 3f), 0.01f)
        assertTrue(state.computeSantaLeftPx(1f, 1080f, 594f, 3f) < -594f)
    }
}
