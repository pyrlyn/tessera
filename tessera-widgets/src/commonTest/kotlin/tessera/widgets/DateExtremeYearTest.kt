package tessera.widgets

import kotlin.test.Test
import kotlin.test.assertEquals

/** Regression tests for Int overflow in calendar arithmetic at the ends of the Int year range. */
class DateExtremeYearTest {
    @Test
    fun epochDayAndDayOfWeekAreCorrectForTheSmallestYear() {
        val jan1 = Date(Int.MIN_VALUE, 1, 1)
        assertEquals(-784353015833L, jan1.toEpochDay())
        assertEquals(jan1, Date.fromEpochDay(jan1.toEpochDay()))
        assertEquals(DayOfWeek.Tuesday, jan1.dayOfWeek)
        assertEquals(DayOfWeek.Friday, Date(Int.MIN_VALUE, 2, 1).dayOfWeek)
        assertEquals(DayOfWeek.Saturday, Date(Int.MIN_VALUE, 3, 1).dayOfWeek)
    }

    @Test
    fun plusDaysCrossesIntoTheSmallestYearCorrectly() {
        assertEquals(Date(Int.MIN_VALUE, 12, 31), Date(Int.MIN_VALUE + 1, 1, 1).plusDays(-1))
        assertEquals(Date(Int.MIN_VALUE + 1, 1, 1), Date(Int.MIN_VALUE, 12, 31).plusDays(1))
    }

    @Test
    fun plusYearsDoesNotOverflowWhenMultipliedByTwelve() {
        assertEquals(Date(2027, 1, 1), Date(2026, 1, 1).plusYears(1))
        assertEquals(Date(2025, 1, 1), Date(2026, 1, 1).plusYears(-1))
        // Results outside the Int year range stop at the nearest representable year.
        assertEquals(Int.MAX_VALUE, Date(2026, 1, 1).plusYears(Int.MAX_VALUE).year)
        assertEquals(Date(-2147481622, 1, 1), Date(2026, 1, 1).plusYears(Int.MIN_VALUE))
        assertEquals(Int.MIN_VALUE, Date(-3000, 1, 1).plusYears(Int.MIN_VALUE).year)
    }
}
