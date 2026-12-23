package tessera.widgets

/** A day of the week, Monday first (ISO 8601 order). */
public enum class DayOfWeek {
    Monday, Tuesday, Wednesday, Thursday, Friday, Saturday, Sunday;

    /** Two-letter English abbreviation: `Mo`, `Tu`, … */
    public val shortName: String get() = name.take(2)

    /** The day [days] after this one (negative goes back), wrapping around the week. */
    public operator fun plus(days: Int): DayOfWeek = entries[(ordinal + days).mod(7)]
}

/**
 * A calendar date in the proleptic Gregorian calendar, without time or time zone: just enough for a
 * [datePicker] without a date-time library.
 *
 * ```
 * val d = Date(2026, 11, 9)
 * d.dayOfWeek            // Monday
 * d.plusDays(30)         // 2026-12-09
 * Date(2024, 1, 31).plusMonths(1)  // 2024-02-29: the day is clamped to the month's length
 * ```
 *
 * [month] runs from 1 (January) to 12 and [day] from 1 to [lengthOfMonth]; other values are rejected.
 * Dates compare chronologically and print as ISO 8601 (`2026-11-09`).
 */
public data class Date(
    /** The year; year 0 is 1 BC, negative years go further back. */
    public val year: Int,
    /** The month, 1 (January) to 12 (December). */
    public val month: Int,
    /** The day of the month, 1 to [lengthOfMonth]. */
    public val day: Int,
) : Comparable<Date> {
    init {
        require(month in 1..12) { "Month must be in 1..12: $month" }
        require(day in 1..daysInMonth(year, month)) { "Day must be in 1..${daysInMonth(year, month)} for $year-$month: $day" }
    }

    /** True when [year] has a February 29. */
    public val isLeapYear: Boolean get() = isLeapYear(year)

    /** Number of days in this date's month (28 to 31). */
    public val lengthOfMonth: Int get() = daysInMonth(year, month)

    /** The day of the week, computed with Sakamoto's method. */
    public val dayOfWeek: DayOfWeek get() = dayOfWeek(year, month, day)

    /** The first day of this date's month. */
    public val firstOfMonth: Date get() = Date(year, month, 1)

    /** The last day of this date's month. */
    public val lastOfMonth: Date get() = Date(year, month, lengthOfMonth)

    /** Days since 1970-01-01 (negative before it). */
    public fun toEpochDay(): Long {
        // Howard Hinnant's days_from_civil.
        val y = year.toLong() - if (month <= 2) 1 else 0
        val era = floorDiv(y, 400)
        val yoe = y - era * 400
        val mp = (month + 9) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    /** The date [days] days later (earlier when negative). */
    public fun plusDays(days: Long): Date = if (days == 0L) this else fromEpochDay(toEpochDay() + days)

    /** The date [days] days later (earlier when negative). */
    public fun plusDays(days: Int): Date = plusDays(days.toLong())

    /** The same day [months] months later (earlier when negative), clamped to the length of the target month. */
    public fun plusMonths(months: Int): Date = plusMonths(months.toLong())

    private fun plusMonths(months: Long): Date {
        if (months == 0L) return this
        val total = year.toLong() * 12 + (month - 1) + months
        val years = floorDiv(total, 12)
        // Beyond the Int range the result cannot be represented; use the closest
        // representable year.
        val y = years.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val m = (total - floorDiv(total, 12) * 12).toInt() + 1
        return Date(y, m, minOf(day, daysInMonth(y, m)))
    }

    /** The same day [years] years later (earlier when negative); February 29 becomes 28 in a common year. */
    public fun plusYears(years: Int): Date = plusMonths(years.toLong() * 12)

    override fun compareTo(other: Date): Int = when {
        year != other.year -> year.compareTo(other.year)
        month != other.month -> month.compareTo(other.month)
        else -> day.compareTo(other.day)
    }

    /** ISO 8601: `2026-11-09` (years outside 0..9999 get a sign and more digits). */
    override fun toString(): String {
        val y = when {
            year < 0 -> "-" + (-year.toLong()).toString().padStart(4, '0')
            year > 9999 -> "+$year"
            else -> year.toString().padStart(4, '0')
        }
        return "$y-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
    }

    /** Calendar arithmetic that does not need a [Date]. */
    public companion object {
        /** English month names, January first. */
        public val monthNames: List<String> = listOf(
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December",
        )

        /** True when [year] is a Gregorian leap year: divisible by 4, except centuries not divisible by 400. */
        public fun isLeapYear(year: Int): Boolean = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)

        /** Number of days in [month] (1..12) of [year]. */
        public fun daysInMonth(year: Int, month: Int): Int {
            require(month in 1..12) { "Month must be in 1..12: $month" }
            return when (month) {
                2 -> if (isLeapYear(year)) 29 else 28
                4, 6, 9, 11 -> 30
                else -> 31
            }
        }

        /** The day of the week of [year]-[month]-[day], with Tomohiko Sakamoto's method. */
        public fun dayOfWeek(year: Int, month: Int, day: Int): DayOfWeek {
            val t = intArrayOf(0, 3, 2, 5, 0, 3, 5, 1, 4, 6, 2, 4)
            val y = year.toLong() - if (month < 3) 1 else 0
            // 0 = Sunday … 6 = Saturday; floorDiv keeps it right for years before 1 AD.
            val sunday0 = (y + floorDiv(y, 4) - floorDiv(y, 100) + floorDiv(y, 400) + t[month - 1] + day).mod(7L).toInt()
            return DayOfWeek.entries[(sunday0 + 6) % 7]
        }

        /** The date [epochDay] days after 1970-01-01. */
        public fun fromEpochDay(epochDay: Long): Date {
            // Howard Hinnant's civil_from_days.
            val z = epochDay + 719468
            val era = floorDiv(z, 146097)
            val doe = z - era * 146097
            val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
            val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / 153
            val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
            val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
            val y = yoe + era * 400 + if (m <= 2) 1 else 0
            return Date(y.toInt(), m, d)
        }

        private fun floorDiv(a: Long, b: Long): Long {
            val q = a / b
            return if ((a % b != 0L) && ((a < 0) != (b < 0))) q - 1 else q
        }
    }
}
