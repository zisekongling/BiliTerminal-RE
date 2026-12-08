package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.VideoCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class YearFilterTest {

    private fun epochSeconds(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.YEAR, year)
        cal.set(Calendar.MONTH, month)
        cal.set(Calendar.DAY_OF_MONTH, day)
        cal.set(Calendar.HOUR_OF_DAY, hour)
        cal.set(Calendar.MINUTE, minute)
        cal.set(Calendar.SECOND, second)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis / 1000L
    }

    private fun cardWithCreated(created: Long): VideoCard = VideoCard().apply {
        this.created = created
    }

    @Test
    fun yearOf_handlesZeroAndNegative() {
        assertEquals(0, YearFilter.yearOf(0L))
        assertEquals(0, YearFilter.yearOf(-100L))
    }

    @Test
    fun yearOf_respectsYearBoundary() {
        val endOf2023 = epochSeconds(2023, Calendar.DECEMBER, 31, 23, 59, 59)
        val startOf2024 = epochSeconds(2024, Calendar.JANUARY, 1, 0, 0, 0)
        assertEquals(2023, YearFilter.yearOf(endOf2023))
        assertEquals(2024, YearFilter.yearOf(startOf2024))
    }

    @Test
    fun yearsOf_emptyListReturnsEmpty() {
        assertTrue(YearFilter.yearsOf(emptyList()).isEmpty())
    }

    @Test
    fun yearsOf_singleYearDeduplicatesAndIgnoresMissing() {
        val t1 = epochSeconds(2024, Calendar.MARCH, 1, 10, 0, 0)
        val t2 = epochSeconds(2024, Calendar.AUGUST, 15, 12, 0, 0)
        val cards = listOf(cardWithCreated(0L), cardWithCreated(t1), cardWithCreated(t2))
        assertEquals(listOf(2024), YearFilter.yearsOf(cards))
    }

    @Test
    fun yearsOf_multipleYearsSortedDescendingAndSupportsViewAtSelector() {
        val c2022 = VideoCard().apply { viewAt = epochSeconds(2022, Calendar.MAY, 1, 8, 0, 0) }
        val c2025 = VideoCard().apply { viewAt = epochSeconds(2025, Calendar.FEBRUARY, 2, 9, 0, 0) }
        val c2023 = VideoCard().apply { viewAt = epochSeconds(2023, Calendar.NOVEMBER, 3, 10, 0, 0) }
        val cZero = VideoCard().apply { viewAt = 0L }

        val years = YearFilter.yearsOf(listOf(c2022, c2025, cZero, c2023)) { it.viewAt }
        assertEquals(listOf(2025, 2023, 2022), years)
    }

    @Test
    fun matchesYear_allYearsAlwaysTrue() {
        assertTrue(YearFilter.matchesYear(0L, YearFilter.ALL_YEARS))
        assertTrue(YearFilter.matchesYear(epochSeconds(2023, Calendar.JUNE, 1, 0, 0, 0), YearFilter.ALL_YEARS))
    }

    @Test
    fun matchesYear_specificYearChecksExactYear() {
        val t2023 = epochSeconds(2023, Calendar.DECEMBER, 31, 23, 59, 59)
        val t2024 = epochSeconds(2024, Calendar.JANUARY, 1, 0, 0, 0)
        assertTrue(YearFilter.matchesYear(t2023, 2023))
        assertFalse(YearFilter.matchesYear(t2024, 2023))
        assertFalse(YearFilter.matchesYear(0L, 2023))
    }

    @Test
    fun beyondYear_detectsStrictlyEarlierYearOnly() {
        val t2024 = epochSeconds(2024, Calendar.JANUARY, 1, 0, 0, 0)
        val t2023 = epochSeconds(2023, Calendar.DECEMBER, 31, 23, 59, 59)
        val t2022 = epochSeconds(2022, Calendar.JUNE, 1, 0, 0, 0)

        assertFalse(YearFilter.beyondYear(t2022, YearFilter.ALL_YEARS))
        assertFalse(YearFilter.beyondYear(t2024, 2023))
        assertFalse(YearFilter.beyondYear(t2023, 2023))
        assertTrue(YearFilter.beyondYear(t2022, 2023))
        assertFalse(YearFilter.beyondYear(0L, 2023))
    }
}
