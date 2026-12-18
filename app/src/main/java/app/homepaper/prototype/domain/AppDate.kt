package app.homepaper.prototype.domain

import java.util.Calendar
import java.util.Locale

enum class AppWeekday(
    val code: String,
    val shortJa: String,
    val fullJa: String,
    val isoDayOfWeek: Int, // 1=Mon .. 7=Sun
) {
    MON("MON", "月", "月曜日", 1),
    TUE("TUE", "火", "火曜日", 2),
    WED("WED", "水", "水曜日", 3),
    THU("THU", "木", "木曜日", 4),
    FRI("FRI", "金", "金曜日", 5),
    SAT("SAT", "土", "土曜日", 6),
    SUN("SUN", "日", "日曜日", 7);

    companion object {
        fun fromCode(code: String?): AppWeekday? =
            entries.firstOrNull { it.code.equals(code?.trim(), ignoreCase = true) }

        fun fromIso(iso: Int): AppWeekday =
            entries.first { it.isoDayOfWeek == iso }

        fun parseCsv(csv: String): List<AppWeekday> =
            csv.split(",")
                .mapNotNull { fromCode(it) }
                .distinct()
                .sortedBy { it.isoDayOfWeek }

        fun toCsv(days: Collection<AppWeekday>): String =
            days.distinct().sortedBy { it.isoDayOfWeek }.joinToString(",") { it.code }
    }
}

/**
 * Pure Kotlin proleptic Gregorian calendar date (works identically from API 24 to API 36
 * without requiring core library desugaring or timezone-sensitive Calendar arithmetic).
 */
data class AppDate(
    val year: Int,
    val month: Int, // 1..12
    val day: Int,   // 1..31
) : Comparable<AppDate> {

    init {
        require(month in 1..12) { "Invalid month: $month" }
        val maxDay = daysInMonth(year, month)
        require(day in 1..maxDay) { "Invalid day $day for $year-$month" }
    }

    val epochDay: Long
        get() = toEpochDay(year, month, day)

    val dayOfWeek: AppWeekday
        get() {
            // 1970-01-01 (epochDay 0) was Thursday (isoDayOfWeek = 4)
            val mod = (((epochDay + 3) % 7) + 7) % 7 // 0=Mon .. 6=Sun
            return AppWeekday.fromIso(mod.toInt() + 1)
        }

    fun plusDays(days: Long): AppDate = fromEpochDay(epochDay + days)

    fun plusDays(days: Int): AppDate = plusDays(days.toLong())

    fun daysUntil(other: AppDate): Long = other.epochDay - this.epochDay

    fun toIsoString(): String =
        String.format(Locale.US, "%04d-%02d-%02d", year, month, day)

    fun formatJapanese(): String =
        "${year}年${month}月${day}日(${dayOfWeek.shortJa})"

    fun formatShortJapanese(): String =
        "${month}/${day}(${dayOfWeek.shortJa})"

    override fun compareTo(other: AppDate): Int = epochDay.compareTo(other.epochDay)

    companion object {
        fun today(): AppDate {
            val cal = Calendar.getInstance()
            return AppDate(
                year = cal.get(Calendar.YEAR),
                month = cal.get(Calendar.MONTH) + 1,
                day = cal.get(Calendar.DAY_OF_MONTH),
            )
        }

        fun isLeapYear(year: Int): Boolean =
            (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

        fun daysInMonth(year: Int, month: Int): Int = when (month) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            2 -> if (isLeapYear(year)) 29 else 28
            else -> throw IllegalArgumentException("Invalid month: $month")
        }

        fun parseIso(value: String?): AppDate? {
            if (value.isNullOrBlank()) return null
            val parts = value.trim().split("-", "/")
            if (parts.size != 3) return null
            val y = parts[0].toIntOrNull() ?: return null
            val m = parts[1].toIntOrNull() ?: return null
            val d = parts[2].toIntOrNull() ?: return null
            if (y !in 1970..2200 || m !in 1..12) return null
            if (d !in 1..daysInMonth(y, m)) return null
            return AppDate(y, m, d)
        }

        /**
         * Civil date to days since 1970-01-01 (Howard Hinnant's exact Gregorian algorithm).
         */
        fun toEpochDay(year: Int, month: Int, day: Int): Long {
            val y = year.toLong() - if (month <= 2) 1L else 0L
            val era = (if (y >= 0) y else y - 399) / 400
            val yoe = y - era * 400
            val m = month.toLong()
            val doy = (153 * (m + if (m > 2) -3 else 9) + 2) / 5 + day - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return era * 146097 + doe - 719468
        }

        /**
         * Days since 1970-01-01 to civil date.
         */
        fun fromEpochDay(epochDay: Long): AppDate {
            val z = epochDay + 719468
            val era = (if (z >= 0) z else z - 146096) / 146097
            val doe = z - era * 146097
            val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
            val y = yoe + era * 400
            val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / 153
            val d = doy - (153 * mp + 2) / 5 + 1
            val m = mp + if (mp < 10) 3 else -9
            val finalYear = y + if (m <= 2) 1 else 0
            return AppDate(finalYear.toInt(), m.toInt(), d.toInt())
        }
    }
}

data class AppTime(val hour: Int, val minute: Int) {
    fun formatHHmm(): String = String.format(Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
}
