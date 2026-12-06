package com.mrndstvndv.search.util

import java.util.Calendar

object SeasonalEasterEgg {
    fun isDecember(calendar: Calendar = Calendar.getInstance()): Boolean =
        calendar.get(Calendar.MONTH) == Calendar.DECEMBER

    fun currentYear(calendar: Calendar = Calendar.getInstance()): Int =
        calendar.get(Calendar.YEAR)
}
