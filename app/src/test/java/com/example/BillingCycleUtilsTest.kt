package com.example

import com.example.data.Billing
import com.example.data.billingSortKey
import com.example.data.calculateActiveCycle
import com.example.data.clampedReadingDay
import com.example.data.daysBetweenBillings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class BillingCycleUtilsTest {

    private fun localCal(year: Int, monthZeroBased: Int, day: Int): Calendar {
        return Calendar.getInstance().apply {
            clear()
            set(year, monthZeroBased, day, 12, 0, 0)
        }
    }

    @Test
    fun daysBetweenBillings_apr20ToMay18_is28Days() {
        val bill1 = Billing(id = 1, month = "Apr", year = 2026, readingDay = 20, prevKwh = 100.0, currentKwh = 200.0, totalAmount = 1000.0)
        val bill2 = Billing(id = 2, month = "May", year = 2026, readingDay = 18, prevKwh = 200.0, currentKwh = 300.0, totalAmount = 1000.0)
        assertEquals(28, daysBetweenBillings(bill1, bill2))
    }

    @Test
    fun clampedReadingDay_handlesLeapAndShortMonths() {
        assertEquals(28, clampedReadingDay(2026, "Feb", 31))
        assertEquals(29, clampedReadingDay(2024, "Feb", 31))
        assertEquals(30, clampedReadingDay(2026, "Apr", 31))
        assertEquals(20, clampedReadingDay(2026, "Jan", 20))
    }

    @Test
    fun activeCycle_withinExpectedMonth_usesCalendarMonthLength() {
        val janBill = Billing(id = 1, month = "Jan", year = 2026, readingDay = 20, prevKwh = 100.0, currentKwh = 200.0, totalAmount = 1000.0)
        val today = localCal(2026, Calendar.FEBRUARY, 10)
        val info = calculateActiveCycle(latestBill = janBill, fallbackCycleDay = 1, todayLocal = today)

        assertEquals(21, info.daysElapsed)
        assertEquals(31, info.expectedCycleDays)
        assertEquals(31, info.projectedCycleDays)
        assertFalse(info.isOrphan)
    }

    @Test
    fun activeCycle_pastExpectedDays_progressesDayByDayUntil45() {
        val janBill = Billing(id = 1, month = "Jan", year = 2026, readingDay = 20, prevKwh = 100.0, currentKwh = 200.0, totalAmount = 1000.0)
        val day34 = localCal(2026, Calendar.FEBRUARY, 23)
        val info34 = calculateActiveCycle(latestBill = janBill, todayLocal = day34)

        assertEquals(34, info34.daysElapsed)
        assertEquals(31, info34.expectedCycleDays)
        assertEquals(34, info34.projectedCycleDays)
        assertFalse(info34.isOrphan)

        val day45 = localCal(2026, Calendar.MARCH, 6)
        val info45 = calculateActiveCycle(latestBill = janBill, todayLocal = day45)
        assertEquals(45, info45.daysElapsed)
        assertEquals(45, info45.projectedCycleDays)
        assertFalse(info45.isOrphan)
    }

    @Test
    fun activeCycle_over45Days_marksOrphan() {
        val janBill = Billing(id = 1, month = "Jan", year = 2026, readingDay = 20, prevKwh = 100.0, currentKwh = 200.0, totalAmount = 1000.0)
        val day46 = localCal(2026, Calendar.MARCH, 7)
        val info46 = calculateActiveCycle(latestBill = janBill, todayLocal = day46)

        assertEquals(46, info46.daysElapsed)
        assertTrue(info46.isOrphan)
    }

    @Test
    fun activeCycle_withNoBills_usesFirstOfCurrentMonth() {
        val feb15 = localCal(2026, Calendar.FEBRUARY, 15)
        val info = calculateActiveCycle(latestBill = null, todayLocal = feb15)

        assertEquals(14, info.daysElapsed)
        assertEquals(28, info.expectedCycleDays)
        assertEquals(28, info.projectedCycleDays)
        assertFalse(info.isOrphan)
    }

    @Test
    fun billingSortKey_ordersByYearMonthThenDay() {
        val early = Billing(id = 1, month = "May", year = 2026, readingDay = 2, prevKwh = 0.0, currentKwh = 10.0, totalAmount = 100.0)
        val late = Billing(id = 2, month = "May", year = 2026, readingDay = 28, prevKwh = 10.0, currentKwh = 20.0, totalAmount = 100.0)
        assertTrue(billingSortKey(early) < billingSortKey(late))
    }
}
