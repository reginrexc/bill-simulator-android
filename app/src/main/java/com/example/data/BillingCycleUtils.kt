package com.example.data

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.max

val BILLING_MONTHS = listOf(
    "Jan", "Feb", "Mar", "Apr", "May", "Jun",
    "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
)

const val ORPHAN_CYCLE_DAYS_THRESHOLD = 45

data class ActiveCycleInfo(
    val daysElapsed: Int,
    val expectedCycleDays: Int,
    val projectedCycleDays: Int,
    val isOrphan: Boolean,
    val cycleStartLabel: String
)

fun monthIndexOf(month: String): Int {
    val idx = BILLING_MONTHS.indexOf(month)
    return if (idx >= 0) idx else 0
}

fun daysInCalendarMonth(year: Int, monthName: String): Int {
    val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, monthIndexOf(monthName))
        set(Calendar.DAY_OF_MONTH, 1)
    }
    return cal.getActualMaximum(Calendar.DAY_OF_MONTH)
}

fun clampedReadingDay(year: Int, monthName: String, day: Int): Int {
    val maxDay = daysInCalendarMonth(year, monthName)
    return day.coerceIn(1, maxDay)
}

fun billingSortKey(billing: Billing): Long {
    return billing.year.toLong() * 12L * 32L +
        monthIndexOf(billing.month).toLong() * 32L +
        billing.readingDay.toLong()
}

private fun utcMidnightCalendar(year: Int, monthIndex: Int, day: Int): Calendar {
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, monthIndex)
        val maxDay = getActualMaximum(Calendar.DAY_OF_MONTH)
        set(Calendar.DAY_OF_MONTH, day.coerceIn(1, maxDay))
    }
}

private fun daysBetweenUtc(start: Calendar, end: Calendar): Int {
    val diffMillis = end.timeInMillis - start.timeInMillis
    return (diffMillis / 86_400_000L).toInt()
}

fun daysBetweenBillings(previous: Billing, current: Billing): Int {
    val prevCal = utcMidnightCalendar(
        previous.year,
        monthIndexOf(previous.month),
        previous.readingDay
    )
    val currCal = utcMidnightCalendar(
        current.year,
        monthIndexOf(current.month),
        current.readingDay
    )
    return max(0, daysBetweenUtc(prevCal, currCal))
}

fun calculateActiveCycle(
    latestBill: Billing?,
    fallbackCycleDay: Int = 1,
    todayLocal: Calendar = Calendar.getInstance()
): ActiveCycleInfo {
    val todayUtc = utcMidnightCalendar(
        todayLocal.get(Calendar.YEAR),
        todayLocal.get(Calendar.MONTH),
        todayLocal.get(Calendar.DAY_OF_MONTH)
    )

    if (latestBill != null) {
        val startDay = clampedReadingDay(latestBill.year, latestBill.month, latestBill.readingDay)
        val startUtc = utcMidnightCalendar(
            latestBill.year,
            monthIndexOf(latestBill.month),
            startDay
        )
        val nextMonthUtc = (startUtc.clone() as Calendar).apply {
            add(Calendar.MONTH, 1)
            val maxNext = getActualMaximum(Calendar.DAY_OF_MONTH)
            set(Calendar.DAY_OF_MONTH, minOf(startDay, maxNext))
        }

        val expectedCycleDays = max(1, daysBetweenUtc(startUtc, nextMonthUtc))
        val daysElapsed = max(1, daysBetweenUtc(startUtc, todayUtc))
        val isOrphan = daysElapsed > ORPHAN_CYCLE_DAYS_THRESHOLD
        val projectedCycleDays = max(expectedCycleDays, daysElapsed)
        val startLabel = "${latestBill.month} $startDay, ${latestBill.year}"

        return ActiveCycleInfo(
            daysElapsed = daysElapsed,
            expectedCycleDays = expectedCycleDays,
            projectedCycleDays = projectedCycleDays,
            isOrphan = isOrphan,
            cycleStartLabel = startLabel
        )
    }

    // Fallback when no bills exist yet: use configured day-of-month cycle
    val currentDay = todayLocal.get(Calendar.DAY_OF_MONTH)
    val startUtc = (todayUtc.clone() as Calendar).apply {
        if (currentDay < fallbackCycleDay) {
            add(Calendar.MONTH, -1)
        }
        val maxStart = getActualMaximum(Calendar.DAY_OF_MONTH)
        set(Calendar.DAY_OF_MONTH, fallbackCycleDay.coerceIn(1, maxStart))
    }
    val endUtc = (startUtc.clone() as Calendar).apply {
        add(Calendar.MONTH, 1)
        val maxEnd = getActualMaximum(Calendar.DAY_OF_MONTH)
        set(Calendar.DAY_OF_MONTH, fallbackCycleDay.coerceIn(1, maxEnd))
    }

    val expectedCycleDays = max(1, daysBetweenUtc(startUtc, endUtc))
    val daysElapsed = max(1, daysBetweenUtc(startUtc, todayUtc))
    val projectedCycleDays = max(expectedCycleDays, daysElapsed)

    return ActiveCycleInfo(
        daysElapsed = daysElapsed,
        expectedCycleDays = expectedCycleDays,
        projectedCycleDays = projectedCycleDays,
        isOrphan = false,
        cycleStartLabel = ""
    )
}
