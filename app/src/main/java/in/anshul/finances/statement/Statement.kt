package `in`.anshul.finances.statement

import `in`.anshul.finances.parse.Categories
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

data class StatementRow(
    val date: LocalDate,
    val details: String,
    val debit: Double,
    val credit: Double,
    /** Balance after this row, when the statement shows it. */
    val balance: Double?,
    /** Order within the file. */
    val index: Int,
) {
    val amount get() = if (debit > 0) debit else credit
    val isDebit get() = debit > 0
}

data class Statement(val rows: List<StatementRow>) {
    val from: LocalDate? get() = rows.minOfOrNull { it.date }
    val to: LocalDate? get() = rows.maxOfOrNull { it.date }
    /** Balance before the first row, worked out from the first row's balance. */
    val opening: Double? get() = rows.firstOrNull()?.let { r -> r.balance?.let { it + r.debit - r.credit } }
    val closing: Double? get() = rows.lastOrNull()?.balance
}

/** Finds the transaction table in any bank's Excel or CSV statement by its column headings. */
object StatementParser {
    private val DATE_WORDS = listOf("txn date", "transaction date", "value date", "date")
    private val DETAIL_WORDS = listOf("details", "description", "narration", "particulars", "remarks", "transaction details")
    private val DEBIT_WORDS = listOf("debit", "withdrawal", "withdrawals", "dr")
    private val CREDIT_WORDS = listOf("credit", "deposit", "deposits", "cr")
    private val AMOUNT_WORDS = listOf("amount", "transaction amount")
    private val TYPE_WORDS = listOf("type", "dr/cr", "cr/dr", "debit/credit")
    private val BALANCE_WORDS = listOf("balance", "closing balance", "available balance")

    private fun norm(s: String) = s.lowercase().replace(Regex("""\(.*?\)|₹|inr|\."""), "").replace(Regex("""\s+"""), " ").trim()

    private fun find(header: List<String>, words: List<String>, exclude: Set<Int> = emptySet()): Int {
        for (w in words) {
            val i = header.indexOfFirst { norm(it) == w }
            if (i >= 0 && i !in exclude) return i
        }
        for (w in words) {
            val i = header.withIndex().indexOfFirst { (idx, h) -> idx !in exclude && norm(h).split(' ').contains(w) }
            if (i >= 0) return i
        }
        return -1
    }

    fun parse(rows: List<List<String>>): Statement {
        val hIndex = rows.indexOfFirst { r ->
            val n = r.map(::norm)
            n.any { it in DATE_WORDS || it.endsWith("date") || it.split(' ').contains("date") } && (n.any { h -> DEBIT_WORDS.any { h.split(' ').contains(it) } } || n.any { it in AMOUNT_WORDS })
        }
        require(hIndex >= 0) { "Could not find the table of transactions in this file" }
        val h = rows[hIndex]
        val date = find(h, DATE_WORDS)
        val bal = find(h, BALANCE_WORDS)
        val details = find(h, DETAIL_WORDS)
        val debit = find(h, DEBIT_WORDS, setOf(bal))
        val credit = find(h, CREDIT_WORDS, setOf(bal, debit))
        val amount = if (debit < 0) find(h, AMOUNT_WORDS) else -1
        val type = if (amount >= 0) find(h, TYPE_WORDS) else -1
        val out = ArrayList<StatementRow>()
        for (r in rows.drop(hIndex + 1)) {
            val d = r.getOrNull(date)?.let(::parseDate) ?: continue
            var dr = r.getOrNull(debit)?.let(::num) ?: 0.0
            var cr = r.getOrNull(credit)?.let(::num) ?: 0.0
            if (amount >= 0) {
                val raw = r.getOrNull(amount).orEmpty()
                val a = num(raw) ?: continue
                val t = (r.getOrNull(type).orEmpty() + " " + raw).lowercase()
                if (t.contains("cr") && !t.contains("dr") || a > 0 && type < 0 && !raw.contains("-")) cr = kotlin.math.abs(a) else dr = kotlin.math.abs(a)
            }
            if (dr == 0.0 && cr == 0.0) continue
            val text = (if (details >= 0) r.getOrNull(details) else r.maxByOrNull { it.length }).orEmpty()
            out += StatementRow(d, cleanDetails(text), dr, cr, r.getOrNull(bal)?.let(::num), out.size)
        }
        return Statement(out)
    }

    /** SBI wraps long text with a newline and a space in the middle of words. */
    fun cleanDetails(s: String) = s.replace("\n ", "").replace(Regex("""\s+"""), " ").trim()

    fun num(s: String): Double? {
        val t = s.replace(",", "").replace("₹", "").replace(Regex("""(?i)\s*(cr|dr)$"""), "").trim()
        if (t.isEmpty()) return null
        return t.toDoubleOrNull()
    }

    private val FORMATS = listOf("dd/MM/yyyy", "dd-MM-yyyy", "d/M/yyyy", "dd/MM/yy", "dd-MM-yy", "dd MMM yyyy", "d MMM yyyy", "dd-MMM-yyyy", "dd-MMM-yy", "dd MMM yy", "yyyy-MM-dd", "dd.MM.yyyy")
        .map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

    fun parseDate(s: String): LocalDate? {
        val t = s.trim().take(11).trim().trimEnd(',')
        if (t.isEmpty()) return null
        t.toDoubleOrNull()?.let { serial -> if (serial in 20000.0..80000.0) return LocalDate.of(1899, 12, 30).plusDays(serial.toLong()) }
        for (f in FORMATS) runCatching { return LocalDate.parse(t.replace(Regex("""\s+"""), " "), f) }
        val first = s.trim().split(' ', ',', 'T').first()
        for (f in FORMATS) runCatching { return LocalDate.parse(first, f) }
        return null
    }
}

/** What a statement line means for your accounts. */
data class Classified(
    val kind: String,
    /** The other account when known (Slice, a card, a loan). */
    val counter: String = "",
    val merchant: String,
    val category: String = "",
)

data class ClassifyConfig(
    /** Your own UPI ids and numbers, e.g. phone number. */
    val selfIds: List<String>,
    val selfName: Regex?,
    val salary: Regex?,
    /** Bank code in UPI lines (NESF, KKBK) to your account id there. */
    val bankCodes: Map<String, String>,
    /** Text in the line to the card or loan account it pays, e.g. a biller code -> the card it pays. */
    val payees: Map<String, String>,
    val accountTypes: Map<String, String>,
)

/** Reads the free text of a bank statement line. Tuned on SBI, with fallbacks that suit most Indian banks. */
object Classifier {
    private val UPI = Regex("""UPI/(DR|CR)/(\d+)/([^/]*)/([^/]*)/([^/\s]*)/?(\S*)""")
    private val IMPS = Regex("""IMPS/\d+/[A-Za-z]+-XX\d+-([^/]+)/""")

    fun ref(details: String): String =
        UPI.find(details)?.groupValues?.get(2) ?: Regex("""IMPS/(\d+)""").find(details)?.groupValues?.get(1) ?: ""

    fun classify(details: String, debit: Boolean, cfg: ClassifyConfig): Classified {
        val d = details
        val low = d.lowercase()
        fun payee(): String? = cfg.payees.entries.firstOrNull { low.contains(it.key.lowercase()) }?.value
        if (low.contains("upilite")) {
            return if (debit) Classified("expense", merchant = "UPI Lite top-up", category = "Other")
            else Classified("income", merchant = "UPI Lite returned", category = "Other income")
        }
        if (low.contains("reversal") || low.contains("refund")) return Classified("refund", merchant = "Refund", category = "Refund")
        if (cfg.salary?.containsMatchIn(d) == true && !debit) return Classified("income", merchant = "Salary", category = "Salary")
        if (low.contains("interest") && !debit) return Classified("income", merchant = "Savings interest", category = "Other income")
        if (low.contains("ret ch") || low.contains("chgs") || low.contains("charges") || low.contains(" amc") || low.contains("e mandate")) {
            return Classified("fee", merchant = if (low.contains("ret ch")) "Bounce charge" else if (low.contains("amc")) "Debit card annual fee" else "Bank charge", category = "Fees and charges")
        }
        if (low.contains("atm wdl") || low.contains("atm cash") || low.contains("atm_wdl")) return Classified("expense", merchant = "ATM cash", category = "Cash")
        if (low.contains("nach") || low.contains("achdr") || low.contains("ach dr")) {
            val to = payee()
            return Classified("emi", counter = to.orEmpty(), merchant = "Auto-debit EMI")
        }
        val m = UPI.find(d)
        if (m == null) {
            val p = payee()
            if (p != null) return Classified(if (cfg.accountTypes[p] == "loan" && !debit) "borrow" else if (debit) "card_payment" else "transfer", p, "Payment")
            IMPS.find(d)?.let { i -> if (!debit) return Classified("income", merchant = i.groupValues[1].trim(), category = "Other income") }
            return if (debit) Classified("expense", merchant = d.take(30), category = "Other") else Classified("income", merchant = d.take(30), category = "Other income")
        }
        val name = m.groupValues[3].trim()
        val bank = m.groupValues[4].trim()
        val vpa = m.groupValues[5]
        val isSelf = cfg.selfIds.any { it.isNotBlank() && vpa.contains(it, ignoreCase = true) } || cfg.selfName?.containsMatchIn(name) == true
        if (isSelf) {
            val own = cfg.bankCodes[bank.uppercase()]
            return if (own != null) {
                Classified("transfer", own, "")
            } else Classified("transfer", "", if (debit) "To your other account" else "From your other account")
        }
        payee()?.let { acc ->
            val type = cfg.accountTypes[acc]
            return when {
                !debit && type == "loan" -> Classified("borrow", acc, name)
                !debit -> Classified("refund", acc, name, "Refund")
                type == "loan" -> Classified("card_payment", acc, "EMI")
                else -> Classified("card_payment", acc, "Card bill")
            }
        }
        if (vpa.contains("pl.ksf", true) || vpa.contains("akaracapit", true)) return Classified("emi", merchant = if (vpa.contains("pl.ksf", true)) "CRED Cash loan" else "Stashfin loan")
        if (vpa.contains("cred.club", true) || vpa.contains("gpay-credi", true)) return Classified("card_payment", merchant = "Card bill via " + if (vpa.contains("cred", true)) "CRED" else "Google Pay")
        if (vpa.contains("cred.utili", true) || vpa.contains("utility", true)) return Classified("expense", merchant = "Bill payment", category = "Bills")
        if (vpa.contains("gpayrechar", true)) return Classified("expense", merchant = "Mobile recharge", category = "Bills")
        if (vpa.contains("bhimcashba", true)) return Classified("cashback", merchant = "BHIM cashback", category = "Cashback")
        if (name.equals("ATM_WDL", true)) return Classified("expense", merchant = "ATM cash", category = "Cash")
        return if (debit) Classified("expense", merchant = name, category = Categories.guess("$name $vpa") ?: "")
        else Classified("income", merchant = name, category = "Other income")
    }
}
