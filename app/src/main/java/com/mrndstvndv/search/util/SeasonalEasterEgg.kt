package com.mrndstvndv.search.util

import java.util.Calendar
import kotlin.random.Random

object SeasonalEasterEgg {
    const val SANTA_ASSET_PACK_URL: String = "https://goba-games.itch.io/low-poly-winter-holiday-pack"

    /**
     * Probability (0f..1f) that Santa's sleigh flies across the sky on a fresh December open
     * (~1 in 20 opens).
     */
    const val SANTA_FLYBY_CHANCE: Float = 0.05f

    fun isDecember(calendar: Calendar = Calendar.getInstance()): Boolean =
        calendar.get(Calendar.MONTH) == Calendar.DECEMBER

    fun currentYear(calendar: Calendar = Calendar.getInstance()): Int =
        calendar.get(Calendar.YEAR)

    fun shouldTriggerSantaFlyby(
        chance: Float = SANTA_FLYBY_CHANCE,
        random: Random = Random.Default,
    ): Boolean = random.nextFloat() < chance.coerceIn(0f, 1f)
}
