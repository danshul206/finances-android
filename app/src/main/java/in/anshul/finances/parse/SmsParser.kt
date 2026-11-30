package `in`.anshul.finances.parse

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** What the parser needs to know about the user's accounts. Comes from the Accounts and Settings tabs. */
data class ParserConfig(
    /** last 4 digits -> account id */
    val accountsByLast4: Map<String, String>,
    /** account id of the Slice borrow line, and the last 4 digits Slice shows for it */
    val borrowAccountId: String? = null,
    val borrowLast4: String? = null,
    /** account that NACH auto-debits pay into (a loan) */
    val nachAccountId: String? = null,
    /** matches the user's own name, so payments to self are transfers */
    val selfPattern: Regex? = null,
    /** matches the employer name on salary credits */
    val salaryPattern: Regex? = null,
    val zone: ZoneId = ZoneId.of("Asia/Kolkata"),
)

enum class Dir { IN, OUT }

data class ParsedEvent(
    val accountId: String?,
    val last4: String?,
    val dir: Dir,
    val amount: Double,
    val kind: String,
    val counterparty: String,
    val category: String?,
    val time: Long,
    val ref: String = "",
    /** Raw figure from "Avl Bal" or "Avl Limit". For cards this is the available limit. */
    val balanceFigure: Double? = null,
    /** The other account, when the message tells us (borrow line, loan). */
    val counterAccountId: String? = null,
    /** The other account is a best guess, a later message may correct it. */
    val counterGuessed: Boolean = false,
    val selfTransfer: Boolean = false,
    val needsReview: Boolean = false,
    val rule: String,
)

sealed class ParseResult {
    data class Events(val events: List<ParsedEvent>) : ParseResult()
    /** OTPs, reminders, offers. Never stored. */
    data object Ignored : ParseResult()
    /** Looks like money moved but no rule understood it. Kept on the phone so it can be reviewed. */
    data class Unknown(val reason: String) : ParseResult()
}

object SmsParser {
    private const val AMT = """([\d,]+(?:\.\d+)?)"""
    private val FLAGS = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    private val MON = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    val SKIP = Regex(
        "OTP|one time password|verification code|is your .*code|will be auto.?(?:debited|paid)|will be debited|Repay Rs|" +
            "overdue|unsuccessful|is due by|due by|outstanding|please pay|pay now|paying now|paused|suspended|disconnection|clear your bill|" +
            "Keep your credit score|heads-up|is being processed|didn.t go through|back on track|successfully paid on|" +
            "Online Payment of Rs|minimum amount due|total amount due|statement (?:is|has been) generated|is due on|" +
            "due date|collect request|requested money|has requested|pre-approved|limit increase",
        FLAGS,
    )

    private val MONEY = Regex("""(?:Rs\.?|INR|₹)\s?[\d,]+""", RegexOption.IGNORE_CASE)
    private val MONEY_VERB = Regex("debited|credited|spent|sent|received|paid|withdrawn|refunded|deposited", RegexOption.IGNORE_CASE)

    private class Rule(pattern: String, val name: String, val handle: (MatchResult, Ctx) -> List<ParsedEvent>?) {
        val rx = Regex(pattern, FLAGS)
    }

    private class Ctx(val cfg: ParserConfig, val smsTime: Long) {
        fun acc(last4: String?): String? = last4?.let { cfg.accountsByLast4[it] }
        fun isSelf(name: String) = cfg.selfPattern?.containsMatchIn(name) == true
        fun at(date: LocalDate?): Long {
            if (date == null) return smsTime
            val sms = Instant.ofEpochMilli(smsTime).atZone(cfg.zone)
            if (date == sms.toLocalDate()) return smsTime
            val t = if (date.isBefore(sms.toLocalDate())) LocalTime.of(23, 59) else LocalTime.MIDNIGHT
            return minOf(LocalDateTime.of(date, t).atZone(cfg.zone).toInstant().toEpochMilli(), smsTime)
        }
    }

    fun amount(s: String): Double = s.replace(",", "").trimEnd('.').toDouble()

    /** 16-Oct-26, 05Aug26, 05-08-26, 05/10/26, 24/08/2026, 2026-08-01, 05/AUG/2026 */
    fun date(s: String): LocalDate? {
        val t = s.trim()
        Regex("""(\d{1,2})[-/]?([A-Za-z]{3})[-/]?(\d{2,4})""").matchEntire(t)?.let { m ->
            val mon = MON.indexOf(m.groupValues[2].lowercase()) + 1
            if (mon == 0) return null
            return safeDate(year(m.groupValues[3]), mon, m.groupValues[1].toInt())
        }
        Regex("""(\d{1,2})[-/](\d{1,2})[-/](\d{2,4})""").matchEntire(t)?.let { m ->
            return safeDate(year(m.groupValues[3]), m.groupValues[2].toInt(), m.groupValues[1].toInt())
        }
        Regex("""(\d{4})-(\d{2})-(\d{2}).*""").matchEntire(t)?.let { m ->
            return safeDate(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        }
        return null
    }

    private fun year(s: String) = s.toInt().let { if (it < 100) it + 2000 else it }
    private fun safeDate(y: Int, m: Int, d: Int): LocalDate? = runCatching { LocalDate.of(y, m, d) }.getOrNull()

    private fun ev(
        c: Ctx, last4: String?, dir: Dir, amount: Double, kind: String, who: String, time: Long,
        ref: String = "", bal: Double? = null, cat: String? = null, counter: String? = null,
        guessed: Boolean = false, self: Boolean = false, review: Boolean = false, rule: String,
    ) = ParsedEvent(
        accountId = c.acc(last4), last4 = last4, dir = dir, amount = Math.round(amount * 100) / 100.0, kind = kind,
        counterparty = who.trim().trimEnd('.'), category = cat, time = time, ref = ref, balanceFigure = bal,
        counterAccountId = counter, counterGuessed = guessed, selfTransfer = self, needsReview = review, rule = rule,
    )

    private val CRED = Regex("""\bcred\b""", RegexOption.IGNORE_CASE)
    private val SLICE = Regex("""\bslice\b|north ?east small fin""", RegexOption.IGNORE_CASE)

    private fun bankDebit(c: Ctx, last4: String, a: Double, who: String, t: Long, ref: String, rule: String): ParsedEvent = when {
        c.isSelf(who) -> ev(c, last4, Dir.OUT, a, "transfer", who, t, ref, self = true, rule = rule)
        CRED.containsMatchIn(who) -> ev(c, last4, Dir.OUT, a, "card_payment", "CRED (card bill)", t, ref, rule = rule)
        SLICE.containsMatchIn(who) && c.cfg.borrowAccountId != null ->
            ev(c, last4, Dir.OUT, a, "card_payment", "Slice payment", t, ref, counter = c.cfg.borrowAccountId, guessed = true, rule = rule)
        else -> ev(c, last4, Dir.OUT, a, "expense", who, t, ref, rule = rule)
    }

    private fun bankCredit(c: Ctx, last4: String, a: Double, who: String, t: Long, ref: String, rule: String): ParsedEvent = when {
        c.cfg.salaryPattern?.containsMatchIn(who) == true -> ev(c, last4, Dir.IN, a, "income", "Salary", t, ref, cat = "Salary", rule = rule)
        c.isSelf(who) -> ev(c, last4, Dir.IN, a, "transfer", who, t, ref, self = true, rule = rule)
        else -> ev(c, last4, Dir.IN, a, "income", who, t, ref, cat = "Other income", review = true, rule = rule)
    }

    private val RULES = listOf(
        Rule("""A/C X\d*?(\d{4}) debited by $AMT on date (\d{1,2}[A-Za-z]{3}\d{2}) trf to (.+?) Refno (\d+)""", "upi_debit") { m, c ->
            val g = m.groupValues
            listOf(bankDebit(c, g[1], amount(g[2]), g[4], c.at(date(g[3])), g[5], "upi_debit"))
        },
        Rule("""A/c ?X*\d*?(\d{4})[- ]?credited by Rs\.? ?$AMT on (?:date )?(\d{1,2}[A-Za-z]{3}\d{2}) (?:transfer from|by|from) (.+?)\(?Ref ?No\.? ?(\d+)""", "upi_credit") { m, c ->
            val g = m.groupValues
            listOf(bankCredit(c, g[1], amount(g[2]), g[4].trim().trimEnd('('), c.at(date(g[3])), g[5], "upi_credit"))
        },
        Rule("""a/c no\. X*\d*?(\d{4}) is credited by Rs\.?$AMT on (\d{2}-\d{2}-\d{2}) by a/c linked to mobile \S+?-(.+?) \(IMPS Ref# ?(\d+)\)""", "imps_credit") { m, c ->
            val g = m.groupValues
            listOf(bankCredit(c, g[1], amount(g[2]), g[4], c.at(date(g[3])), g[5], "imps_credit"))
        },
        Rule("""A/C X*\d*?(\d{4}) has a debit by NACH of Rs $AMT on (\d{2}/\d{2}/\d{2})\. Avl Bal Rs $AMT""", "nach") { m, c ->
            val g = m.groupValues
            listOf(
                ev(c, g[1], Dir.OUT, amount(g[2]), "emi", "Loan EMI (auto-debit)", c.at(date(g[3])), bal = amount(g[4]),
                    counter = c.cfg.nachAccountId, guessed = true, rule = "nach"),
            )
        },
        Rule("""AC X*\d*?(\d{4}) Debited INR $AMT on (\d{2}/\d{2}/\d{2}) ?-(.+?)\. Avl Bal INR $AMT""", "bank_charge") { m, c ->
            val g = m.groupValues
            listOf(ev(c, g[1], Dir.OUT, amount(g[2]), "fee", g[4].trim() + " (bank charge)", c.at(date(g[3])), bal = amount(g[5]),
                cat = "Fees and charges", rule = "bank_charge"))
        },
        Rule("""^(.+?) bill of INR $AMT paid for .+? from your .+? account \(XX(\d{4})\)""", "bill") { m, c ->
            val g = m.groupValues
            listOf(ev(c, g[3], Dir.OUT, amount(g[2]), "expense", g[1].trim() + " bill", c.smsTime, cat = "Bills", rule = "bill"))
        },
        Rule("""Rs\. ?$AMT sent from a/c xx(\d{4}) to slice on (\d{2}-[A-Za-z]{3}-\d{2}) \(Ref: (\d+)\)""", "slice_pay") { m, c ->
            val g = m.groupValues
            listOf(ev(c, g[2], Dir.OUT, amount(g[1]), "card_payment", "Payment via Slice", c.at(date(g[3])), g[4],
                counter = c.cfg.borrowAccountId, guessed = true, review = true, rule = "slice_pay"))
        },
        Rule("""Rs\. ?$AMT sent from a/c xx(\d{4}) on (\d{2}-[A-Za-z]{3}-\d{2}) to (.+?) \(UPI Ref: (\d+)\)""", "slice_sent") { m, c ->
            val g = m.groupValues
            listOf(bankDebit(c, g[2], amount(g[1]), g[4], c.at(date(g[3])), g[5], "slice_sent"))
        },
        Rule("""Rs\. ?$AMT received in A/c (\d{4}) from A/c (\d+) on (\d{2}-[A-Za-z]{3}-\d{2})\. \(Ref ID: (\d+)\)\. Avl Bal Rs\. ?$AMT""", "slice_in") { m, c ->
            val g = m.groupValues
            val a = amount(g[1]); val t = c.at(date(g[4])); val bal = amount(g[6])
            val fromLast4 = g[3].takeLast(4)
            val e = when {
                c.cfg.borrowLast4 != null && fromLast4 == c.cfg.borrowLast4 ->
                    ev(c, g[2], Dir.IN, a, "borrow", "Slice borrow", t, g[5], bal, counter = c.cfg.borrowAccountId, rule = "slice_in")
                c.acc(fromLast4) != null ->
                    ev(c, g[2], Dir.IN, a, "transfer", "From your account", t, g[5], bal, counter = c.acc(fromLast4), rule = "slice_in")
                else -> ev(c, g[2], Dir.IN, a, "transfer", "Money added", t, g[5], bal, review = true, rule = "slice_in")
            }
            listOf(e)
        },
        Rule("""UPI payment of Rs\. ?$AMT from a/c xx(\d{4}) on (\d{2}-[A-Za-z]{3}-\d{2}) to (.+?) is (?:pending|successful)""", "slice_status") { m, c ->
            val g = m.groupValues
            listOf(bankDebit(c, g[2], amount(g[1]), g[4], c.at(date(g[3])), "", "slice_status"))
        },
        Rule("""Rs\. ?$AMT spent at (.+?)\. Card: (\d{4}) Time: (\d{2}/\d{2}/\d{4}).+?Avl Limit: Rs\. ?$AMT""", "card_spent") { m, c ->
            val g = m.groupValues
            listOf(ev(c, g[3], Dir.OUT, amount(g[1]), "expense", g[2], c.at(date(g[4])), bal = amount(g[5]), rule = "card_spent"))
        },
        Rule("""Rs\. ?$AMT debited at (.+?) \(fuel surcharge\)\. Card: (\d{4}) Time: (\d{2}/\d{2}/\d{4}).+?Avl Balance: Rs\. ?$AMT""", "fuel_fee") { m, c ->
            val g = m.groupValues
            listOf(ev(c, g[3], Dir.OUT, amount(g[1]), "fee", "Fuel surcharge, " + g[2].trim(), c.at(date(g[4])), bal = amount(g[5]),
                cat = "Fees and charges", rule = "fuel_fee"))
        },
        Rule("""Rs\. ?$AMT credited to your card (\d{4})\. Avl Balance: Rs\. ?$AMT""", "card_credit") { m, c ->
            val g = m.groupValues
            listOf(ev(c, g[2], Dir.IN, amount(g[1]), "card_payment", "Card bill paid", c.smsTime, bal = amount(g[3]), rule = "card_credit"))
        },
        Rule("""Spent INR $AMT using .{0,40}?Credit Card no\. XX(\d{4}) on (\d{2}-\d{2}-\d{2}) [\d:]+ IST at (.+?)\. Avl limit: INR $AMT""", "cc_spent") { m, c ->
            val g = m.groupValues
            listOf(ev(c, g[2], Dir.OUT, amount(g[1]), "expense", g[4], c.at(date(g[3])), bal = amount(g[5]), rule = "cc_spent"))
        },
        Rule("""Payment of INR $AMT has been received towards your .{0,40}?Credit Card XX(\d{4}) on (\d{2}-\d{2}-\d{2})""", "cc_paid") { m, c ->
            val g = m.groupValues
            listOf(ev(c, g[2], Dir.IN, amount(g[1]), "card_payment", "Card bill paid", c.at(date(g[3])), rule = "cc_paid"))
        },
        Rule("""INR $AMT cashback has been credited to your .{0,60}?Credit Card no\. XX(\d{4})""", "cashback") { m, c ->
            val g = m.groupValues
            listOf(ev(c, g[2], Dir.IN, amount(g[1]), "cashback", "Card cashback", c.smsTime, cat = "Cashback", rule = "cashback"))
        },
        Rule("""Txn Rs\.? ?$AMT On .{0,30}?Card (\d{4}) At (.+?) by UPI (\d+) On (\d{2})-(\d{2})""", "card_upi") { m, c ->
            val g = m.groupValues
            val smsDate = Instant.ofEpochMilli(c.smsTime).atZone(c.cfg.zone).toLocalDate()
            var d = safeDate(smsDate.year, g[6].toInt(), g[5].toInt())
            if (d != null && d.isAfter(smsDate)) d = d.minusYears(1)
            listOf(ev(c, g[2], Dir.OUT, amount(g[1]), "expense", g[3], c.at(d), g[4], rule = "card_upi"))
        },
        Rule("""Spent Rs\.? ?$AMT On .{0,30}?Card (\d{4}) At (.+?) On (\d{4}-\d{2}-\d{2})""", "card_spent2") { m, c ->
            val g = m.groupValues
            listOf(ev(c, g[2], Dir.OUT, amount(g[1]), "expense", g[3], c.at(date(g[4])), rule = "card_spent2"))
        },
        Rule("""PAYMENT OF Rs\.? ?$AMT RECEIVED TOWARDS YOUR CREDIT CARD ENDING WITH (\d{4}).*?AVAILABLE LIMIT IS RS\.? ?$AMT""", "cc_paid2") { m, c ->
            val g = m.groupValues
            listOf(ev(c, g[2], Dir.IN, amount(g[1]), "card_payment", "Card bill paid", c.smsTime, bal = amount(g[3]), rule = "cc_paid2"))
        },
        Rule("""Rs\.? ?$AMT refunded by (.+?) on .+?adjusted against .{0,30}?Card (\d{4})""", "refund") { m, c ->
            val g = m.groupValues
            listOf(ev(c, g[3], Dir.IN, amount(g[1]), "refund", "Refund, " + g[2].trim(), c.smsTime, cat = "Refund", rule = "refund"))
        },
        Rule("""UPI LITE disabled successfully on .+? and Rs\.? ?$AMT transferred in your a/c no\. XX(\d{4})""", "upi_lite") { m, c ->
            val g = m.groupValues
            listOf(ev(c, g[2], Dir.IN, amount(g[1]), "transfer", "From UPI Lite", c.smsTime, rule = "upi_lite"))
        },
    )

    private val ACCT_DIGITS = Regex("""(?:a/c|ac|acct|account|card)\s*(?:no\.?)?\s*(?:ending\s*(?:with)?)?\s*[:\-]?\s*[x*]*(\d{4})\b""", RegexOption.IGNORE_CASE)
    private val GEN_AMT = Regex("""(?:Rs\.?|INR|₹)\s?([\d,]+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
    private val GEN_OUT = Regex("""\b(debited|spent|withdrawn|sent|paid)\b""", RegexOption.IGNORE_CASE)
    private val GEN_IN = Regex("""\b(credited|received|deposited|refunded)\b""", RegexOption.IGNORE_CASE)
    private val GEN_WHO = Regex("""\b(?:at|to|trf to|towards|from|by)\s+([A-Za-z][A-Za-z0-9 .&@_-]{1,40}?)(?=\s+(?:on|ref|via|using|upi|avl|info)\b|[.,(]|$)""", RegexOption.IGNORE_CASE)
    private val GEN_BAL = Regex("""Avl\.?\s?(?:Bal(?:ance)?|Lmt|Limit)[:\s]*(?:is\s*)?(?:Rs\.?|INR|₹)?\s?([\d,]+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)

    /** Last resort for formats no rule knows: needs a known account number, an amount and a clear verb. */
    private fun generic(t: String, c: Ctx): ParsedEvent? {
        val last4 = ACCT_DIGITS.findAll(t).map { it.groupValues[1] }.firstOrNull { c.acc(it) != null } ?: return null
        val amt = GEN_AMT.find(t)?.groupValues?.get(1)?.let(::amount) ?: return null
        val outM = GEN_OUT.find(t)
        val inM = GEN_IN.find(t)
        val dir = when {
            outM != null && (inM == null || outM.range.first < inM.range.first) -> Dir.OUT
            inM != null -> Dir.IN
            else -> return null
        }
        val who = GEN_WHO.findAll(t).map { it.groupValues[1].trim() }
            .firstOrNull { w -> !w.matches(Regex("""(?i)(?:your|a/c|ac|account|card|x+\d*|\d+).*""")) } ?: ""
        val bal = GEN_BAL.find(t)?.groupValues?.get(1)?.let(::amount)
        return if (dir == Dir.OUT) {
            if (c.isSelf(who)) ev(c, last4, Dir.OUT, amt, "transfer", who, c.smsTime, bal = bal, self = true, review = true, rule = "generic")
            else ev(c, last4, Dir.OUT, amt, "expense", who, c.smsTime, bal = bal, review = true, rule = "generic")
        } else {
            if (c.isSelf(who)) ev(c, last4, Dir.IN, amt, "transfer", who, c.smsTime, bal = bal, self = true, review = true, rule = "generic")
            else ev(c, last4, Dir.IN, amt, "income", who, c.smsTime, bal = bal, cat = "Other income", review = true, rule = "generic")
        }
    }

    fun normalise(body: String) = body.replace(Regex("""\s+"""), " ").trim()

    fun parse(body: String, smsTime: Long, cfg: ParserConfig): ParseResult {
        val t = normalise(body)
        if (SKIP.containsMatchIn(t)) return ParseResult.Ignored
        val c = Ctx(cfg, smsTime)
        for (r in RULES) {
            val m = r.rx.find(t) ?: continue
            val events = runCatching { r.handle(m, c) }.getOrNull() ?: return ParseResult.Unknown("Rule ${r.name} failed")
            if (events.any { it.accountId == null }) {
                return ParseResult.Unknown("Account ending ${events.first().last4} is not in your accounts")
            }
            return ParseResult.Events(events)
        }
        generic(t, c)?.let { return ParseResult.Events(listOf(it)) }
        return if (MONEY.containsMatchIn(t) && MONEY_VERB.containsMatchIn(t)) ParseResult.Unknown("No rule for this message")
        else ParseResult.Ignored
    }
}
