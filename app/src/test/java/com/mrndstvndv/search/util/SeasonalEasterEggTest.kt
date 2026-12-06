package com.mrndstvndv.search.util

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
}
