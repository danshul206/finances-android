package `in`.anshul.finances.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToLong

val ZONE: ZoneId = ZoneId.of("Asia/Kolkata")

fun newId(): String = UUID.randomUUID().toString()
fun now(): Long = System.currentTimeMillis()

/** Merchant name reduced to a key for matching: upper case, single spaces. */
fun merchantKey(merchant: String): String = merchant.uppercase().replace(Regex("""\s+"""), " ").trim()

object Money {
    /** Indian grouping: 1,03,376.25. Paise are dropped when they are zero, unless [paise] is true. */
    fun format(value: Double, paise: Boolean = false, sign: Boolean = false): String {
        val neg = value < 0
        val cents = (abs(value) * 100).roundToLong()
        val rupees = cents / 100
        val p = cents % 100
        val s = rupees.toString()
        val grouped = if (s.length <= 3) s else {
            val head = s.dropLast(3)
            val tail = s.takeLast(3)
            head.reversed().chunked(2).joinToString(",").reversed() + "," + tail
        }
        val frac = if (paise || p != 0L) "." + p.toString().padStart(2, '0') else ""
        val prefix = when {
            neg -> "−"
            sign && value > 0 -> "+"
            else -> ""
        }
        return "$prefix₹$grouped$frac"
    }

    /** Short form for tight spaces: ₹1.2L, ₹45K, ₹980 */
    fun short(value: Double): String {
        val a = abs(value)
        val sign = if (value < 0) "−" else ""
        return when {
            a >= 1_00_000 -> sign + "₹" + trim(a / 1_00_000) + "L"
            a >= 1_000 -> sign + "₹" + trim(a / 1_000) + "K"
            else -> sign + "₹" + a.roundToLong()
        }
    }

    private fun trim(v: Double): String {
        val r = (v * 10).roundToLong() / 10.0
        return if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString()
    }

    fun parse(text: String): Double? = text.replace(",", "").replace("₹", "").trim().toDoubleOrNull()
}

object Dates {
    private val dayFmt = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)
    private val dayYearFmt = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH)
    private val shortFmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
    val sheetDateTime: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val sheetMinutes: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    val sheetDate: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun toLocal(ms: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZONE)
    fun date(ms: Long): LocalDate = toLocal(ms).toLocalDate()
    fun ms(dt: LocalDateTime): Long = dt.atZone(ZONE).toInstant().toEpochMilli()
    fun startOfDay(d: LocalDate): Long = ms(d.atStartOfDay())
    fun today(): LocalDate = LocalDate.now(ZONE)

    /** Round to the minute: the sheet stores minutes, so this keeps both copies equal. */
    fun minute(ms: Long): Long = ms - ms % 60_000

    fun toSheet(ms: Long): String = toLocal(ms).format(sheetDateTime)
    fun fromSheet(s: String): Long? {
        val t = s.trim()
        if (t.isEmpty()) return null
        return runCatching { ms(LocalDateTime.parse(t, sheetDateTime)) }.getOrNull()
            ?: runCatching { ms(LocalDateTime.parse(t.take(16), sheetMinutes)) }.getOrNull()
            ?: runCatching { startOfDay(LocalDate.parse(t.take(10))) }.getOrNull()
    }

    /** Drop milliseconds: the sheet keeps seconds. */
    fun second(ms: Long): Long = ms - ms % 1000

    fun dayLabel(d: LocalDate, today: LocalDate = today()): String = when (ChronoUnit.DAYS.between(d, today)) {
        0L -> "Today"
        1L -> "Yesterday"
        -1L -> "Tomorrow"
        else -> if (d.year == today.year) d.format(dayFmt) else d.format(dayYearFmt)
    }

    fun dueLabel(d: LocalDate, today: LocalDate = today()): String {
        val days = ChronoUnit.DAYS.between(today, d)
        return when {
            days == 0L -> "Today"
            days == 1L -> "Tomorrow"
            days < 0 -> if (days == -1L) "Yesterday" else "${-days} days ago"
            days < 7 -> d.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))
            else -> d.format(shortFmt)
        }
    }

    fun short(d: LocalDate): String = d.format(shortFmt)
    fun time(ms: Long): String = toLocal(ms).format(timeFmt)
    fun month(ym: YearMonth): String = ym.format(monthFmt)
    fun monthShort(ym: YearMonth): String = ym.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH))

    fun ago(ms: Long, nowMs: Long = now()): String {
        val mins = (nowMs - ms) / 60_000
        return when {
            ms == 0L -> "never"
            mins < 1 -> "just now"
            mins < 60 -> "$mins min ago"
            mins < 24 * 60 -> "${mins / 60} h ago"
            else -> "${mins / (24 * 60)} days ago"
        }
    }
}
