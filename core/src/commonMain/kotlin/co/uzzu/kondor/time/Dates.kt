package co.uzzu.kondor.time

/** Parses front matter dates such as `2020-01-02`, `2020-01-02T03:04:05+09:00` or `2020-01-02 03:04:05Z`. */
object Dates {
    private val Pattern = Regex(
        """(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2})(?:\.(\d+))?)?)?\s*(Z|[+-]\d{2}:?\d{2})?""",
    )

    private const val SecondsPerHour = 3600
    private const val SecondsPerMinute = 60
    private const val NanoDigits = 9

    /** Parses [value]; dates without an offset are in UTC. Returns null when it is not a date. */
    @Suppress("MagicNumber")
    fun parse(value: Any?): GoTime? {
        if (value is GoTime) {
            return value
        }
        val s = value?.toString()?.trim() ?: return null
        val m = Pattern.matchEntire(s) ?: return null
        val g = m.groupValues
        val zone = g[8]
        val offset = when {
            zone.isEmpty() || zone == "Z" -> {
                0
            }
            else -> {
                val digits = zone.substring(1).replace(":", "")
                val seconds = digits.substring(0, 2).toInt() * SecondsPerHour + digits.substring(2).toInt() * SecondsPerMinute
                if (zone[0] == '-') { -seconds } else { seconds }
            }
        }
        val zoneName = if (offset == 0) { "UTC" } else { "" }
        val nanos = g[7].takeIf { it.isNotEmpty() }?.padEnd(NanoDigits, '0')?.take(NanoDigits)?.toInt() ?: 0
        return GoTime.of(
            year = g[1].toInt(),
            month = g[2].toInt(),
            day = g[3].toInt(),
            hour = g[4].toIntOrNull() ?: 0,
            minute = g[5].toIntOrNull() ?: 0,
            second = g[6].toIntOrNull() ?: 0,
            nanos = nanos,
            offset = offset,
            zone = zoneName,
        )
    }
}
