package co.uzzu.kondor.time

import co.uzzu.kondor.template.TemplateFunction
import co.uzzu.kondor.template.TemplateObject
import co.uzzu.kondor.template.Zeroable
import kotlin.math.abs

/**
 * An instant with a fixed UTC offset, formatted with Go's reference-time layouts (`2006-01-02 15:04:05 -0700 MST`).
 */
class GoTime(
    val epochSeconds: Long,
    val nanos: Int = 0,
    val offsetSeconds: Int = 0,
    /** Zone abbreviation, e.g. `UTC` or `JST`; empty for a fixed offset without a name. */
    val zoneName: String = "UTC",
) : TemplateObject, Zeroable, Comparable<GoTime> {
    private val localSeconds = epochSeconds + offsetSeconds
    private val days = floorDiv(localSeconds, SecondsPerDay)
    private val secondOfDay = (localSeconds - days * SecondsPerDay).toInt()
    private val civil = civilFromDays(days)

    val year: Int get() = civil.first
    val month: Int get() = civil.second
    val day: Int get() = civil.third
    val hour: Int get() = secondOfDay / SecondsPerHour
    val minute: Int get() = secondOfDay % SecondsPerHour / SecondsPerMinute
    val second: Int get() = secondOfDay % SecondsPerMinute

    /** 0 = Sunday. */
    val weekday: Int get() = floorMod(days + EpochWeekday, DaysPerWeek)
    val yearDay: Int get() = (days - daysFromCivil(year, 1, 1)).toInt() + 1

    override val isZero: Boolean get() = epochSeconds == ZeroEpochSeconds && nanos == 0

    override val typeName: String get() = "time.Time"

    override fun compareTo(other: GoTime): Int =
        compareValuesBy(this, other, { it.epochSeconds }, { it.nanos })

    override fun equals(other: Any?): Boolean =
        other is GoTime && other.epochSeconds == epochSeconds && other.nanos == nanos && other.offsetSeconds == offsetSeconds

    override fun hashCode(): Int = epochSeconds.hashCode() * 31 + nanos

    fun inOffset(offset: Int, zone: String): GoTime = GoTime(epochSeconds, nanos, offset, zone)

    fun utc(): GoTime = inOffset(0, "UTC")

    @Suppress("CyclomaticComplexMethod")
    override fun member(name: String): TemplateFunction? = when (name) {
        "Format" -> {
            TemplateFunction { format(it[0].toString()) }
        }
        "FormatPattern" -> {
            TemplateFunction { DatePattern.format(this, it[0].toString()) }
        }
        "IsZero" -> {
            TemplateFunction { isZero }
        }
        "Year" -> {
            TemplateFunction { year.toLong() }
        }
        "Month" -> {
            TemplateFunction { GoMonth(month) }
        }
        "Day" -> {
            TemplateFunction { day.toLong() }
        }
        "Hour" -> {
            TemplateFunction { hour.toLong() }
        }
        "Minute" -> {
            TemplateFunction { minute.toLong() }
        }
        "Second" -> {
            TemplateFunction { second.toLong() }
        }
        "Weekday" -> {
            TemplateFunction { GoWeekday(weekday) }
        }
        "YearDay" -> {
            TemplateFunction { yearDay.toLong() }
        }
        "Unix" -> {
            TemplateFunction { epochSeconds }
        }
        "UTC" -> {
            TemplateFunction { utc() }
        }
        "Local" -> {
            TemplateFunction { this }
        }
        "String" -> {
            TemplateFunction { toString() }
        }
        "Before" -> {
            TemplateFunction { this < it[0] as GoTime }
        }
        "After" -> {
            TemplateFunction { this > it[0] as GoTime }
        }
        "Equal" -> {
            TemplateFunction { compareTo(it[0] as GoTime) == 0 }
        }
        else -> {
            null
        }
    }

    override fun toString(): String = format("2006-01-02 15:04:05.999999999 -0700 MST")

    /** Formats this time with a Go layout. */
    fun format(layout: String): String {
        val sb = StringBuilder()
        var rest = layout
        while (rest.isNotEmpty()) {
            val (prefix, std, suffix) = Layout.nextChunk(rest)
            sb.append(prefix)
            if (std == null) {
                break
            }
            appendChunk(sb, std)
            rest = suffix
        }
        return sb.toString()
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod", "MagicNumber")
    private fun appendChunk(sb: StringBuilder, std: Layout.Chunk) {
        when (std.kind) {
            Layout.Kind.LongMonth -> {
                sb.append(MonthNames[month - 1])
            }
            Layout.Kind.Month -> {
                sb.append(MonthNames[month - 1].take(3))
            }
            Layout.Kind.NumMonth -> {
                sb.append(month)
            }
            Layout.Kind.ZeroMonth -> {
                sb.append(pad2(month))
            }
            Layout.Kind.LongWeekDay -> {
                sb.append(DayNames[weekday])
            }
            Layout.Kind.WeekDay -> {
                sb.append(DayNames[weekday].take(3))
            }
            Layout.Kind.Day -> {
                sb.append(day)
            }
            Layout.Kind.UnderDay -> {
                sb.append(if (day < 10) { " $day" } else day.toString())
            }
            Layout.Kind.ZeroDay -> {
                sb.append(pad2(day))
            }
            Layout.Kind.UnderYearDay -> {
                sb.append(yearDay.toString().padStart(3, ' '))
            }
            Layout.Kind.ZeroYearDay -> {
                sb.append(yearDay.toString().padStart(3, '0'))
            }
            Layout.Kind.Hour -> {
                sb.append(pad2(hour))
            }
            Layout.Kind.Hour12 -> {
                sb.append(hour12())
            }
            Layout.Kind.ZeroHour12 -> {
                sb.append(pad2(hour12()))
            }
            Layout.Kind.Minute -> {
                sb.append(minute)
            }
            Layout.Kind.ZeroMinute -> {
                sb.append(pad2(minute))
            }
            Layout.Kind.Second -> {
                sb.append(second)
            }
            Layout.Kind.ZeroSecond -> {
                sb.append(pad2(second))
            }
            Layout.Kind.LongYear -> {
                sb.append(longYear())
            }
            Layout.Kind.Year -> {
                sb.append(pad2(floorMod(year.toLong(), Hundred)))
            }
            Layout.Kind.PM -> {
                sb.append(if (hour >= Noon) { "PM" } else { "AM" })
            }
            Layout.Kind.Pm -> {
                sb.append(if (hour >= Noon) { "pm" } else { "am" })
            }
            Layout.Kind.TZ -> {
                sb.append(zoneName.ifEmpty { offset(colon = false, seconds = false, short = false) })
            }
            Layout.Kind.FracSecond0 -> {
                sb.append(std.separator).append(fraction(std.digits, trim = false))
            }
            Layout.Kind.FracSecond9 -> {
                fraction(std.digits, trim = true).takeIf { it.isNotEmpty() }?.let {
                    sb.append(std.separator).append(it)
                }
            }
            else -> {
                sb.append(zoneChunk(std.kind))
            }
        }
    }

    private fun zoneChunk(kind: Layout.Kind): String {
        val iso = kind.name.startsWith("ISO")
        if (iso && offsetSeconds == 0) {
            return "Z"
        }
        return when (kind) {
            Layout.Kind.NumTZ, Layout.Kind.ISO8601TZ -> {
                offset(colon = false, seconds = false, short = false)
            }
            Layout.Kind.NumColonTZ, Layout.Kind.ISO8601ColonTZ -> {
                offset(colon = true, seconds = false, short = false)
            }
            Layout.Kind.NumShortTZ, Layout.Kind.ISO8601ShortTZ -> {
                offset(colon = false, seconds = false, short = true)
            }
            Layout.Kind.NumSecondsTz, Layout.Kind.ISO8601SecondsTZ -> {
                offset(colon = false, seconds = true, short = false)
            }
            else -> {
                offset(colon = true, seconds = true, short = false)
            }
        }
    }

    private fun hour12(): Int = (hour % Noon).let { if (it == 0) { Noon } else { it } }

    @Suppress("MagicNumber")
    private fun longYear(): String {
        val y = year
        return if (y < 0) { "-" + abs(y).toString().padStart(4, '0') } else y.toString().padStart(4, '0')
    }

    private fun offset(colon: Boolean, seconds: Boolean, short: Boolean): String {
        val sign = if (offsetSeconds < 0) { '-' } else { '+' }
        val total = abs(offsetSeconds)
        val sb = StringBuilder().append(sign).append(pad2(total / SecondsPerHour))
        if (short) {
            return sb.toString()
        }
        if (colon) {
            sb.append(':')
        }
        sb.append(pad2(total % SecondsPerHour / SecondsPerMinute))
        if (seconds) {
            if (colon) {
                sb.append(':')
            }
            sb.append(pad2(total % SecondsPerMinute))
        }
        return sb.toString()
    }

    private fun fraction(digits: Int, trim: Boolean): String {
        val s = nanos.toString().padStart(NanoDigits, '0').take(digits)
        return if (trim) { s.trimEnd('0') } else { s }
    }

    companion object {
        private const val SecondsPerMinute = 60
        private const val SecondsPerHour = 3600
        private const val SecondsPerDay = 86_400L
        private const val DaysPerWeek = 7L
        private const val EpochWeekday = 4L
        private const val Noon = 12
        private const val Hundred = 100L
        private const val NanoDigits = 9
        private const val DaysPer400Years = 146_097L
        private const val DaysToEpoch = 719_468L
        private const val YearOfEra = 399L
        private const val MonthShift = 3
        private const val MonthsPerYear = 12
        private const val DaysIn5Months = 153
        private const val Ten = 10

        /** Seconds from 1970 to Go's zero time, January 1, year 1, 00:00:00 UTC. */
        const val ZeroEpochSeconds = -62_135_596_800L

        val Zero = GoTime(ZeroEpochSeconds, 0, 0, "UTC")

        val MonthNames = listOf(
            "January", "February", "March", "April", "May", "June", "July", "August", "September", "October",
            "November", "December",
        )
        val DayNames = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")

        private fun pad2(n: Int): String = if (n < Ten) { "0$n" } else n.toString()

        private fun pad2(n: Long): String = if (n < Ten) { "0$n" } else n.toString()

        fun floorDiv(a: Long, b: Long): Long = Math.floorDivCompat(a, b)

        fun floorMod(a: Long, b: Long): Int = (a - floorDiv(a, b) * b).toInt()

        /** Days since 1970-01-01 for a proleptic Gregorian date. */
        @Suppress("MagicNumber")
        fun daysFromCivil(year: Int, month: Int, day: Int): Long {
            val y = (if (month <= 2) { year - 1 } else { year }).toLong()
            val era = floorDiv(y, YearOfEra + 1)
            val yoe = y - era * (YearOfEra + 1)
            val mp = (month + if (month > 2) { -MonthShift } else { MonthsPerYear - MonthShift }).toLong()
            val doy = (DaysIn5Months * mp + 2) / 5 + day - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return era * DaysPer400Years + doe - DaysToEpoch
        }

        @Suppress("MagicNumber")
        private fun civilFromDays(daysSinceEpoch: Long): Triple<Int, Int, Int> {
            val z = daysSinceEpoch + DaysToEpoch
            val era = floorDiv(z, DaysPer400Years)
            val doe = z - era * DaysPer400Years
            val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / (DaysPer400Years - 1)) / 365
            val y = yoe + era * (YearOfEra + 1)
            val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / DaysIn5Months
            val d = (doy - (DaysIn5Months * mp + 2) / 5 + 1).toInt()
            val m = (if (mp < Ten) { mp + MonthShift } else mp - (MonthsPerYear - MonthShift)).toInt()
            return Triple((if (m <= 2) { y + 1 } else { y }).toInt(), m, d)
        }

        @Suppress("LongParameterList")
        fun of(
            year: Int,
            month: Int,
            day: Int,
            hour: Int,
            minute: Int,
            second: Int,
            nanos: Int,
            offset: Int,
            zone: String,
        ): GoTime {
            val local = daysFromCivil(year, month, day) * SecondsPerDay +
                hour * SecondsPerHour + minute * SecondsPerMinute + second
            return GoTime(local - offset, nanos, offset, zone)
        }
    }
}

/** Go's `time.Month`, which prints as its English name. */
class GoMonth(val value: Int) : Comparable<GoMonth> {
    override fun toString(): String = GoTime.MonthNames[value - 1]

    override fun compareTo(other: GoMonth): Int = value.compareTo(other.value)

    override fun equals(other: Any?): Boolean = other is GoMonth && other.value == value

    override fun hashCode(): Int = value
}

/** Go's `time.Weekday`, which prints as its English name. */
data class GoWeekday(val value: Int) {
    override fun toString(): String = GoTime.DayNames[value]

    override fun equals(other: Any?): Boolean = other is GoWeekday && other.value == value

    override fun hashCode(): Int = value
}

private object Math {
    fun floorDivCompat(a: Long, b: Long): Long {
        val q = a / b
        return if (a % b != 0L && a xor b < 0L) { q - 1 } else { q }
    }
}
