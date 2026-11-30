package `in`.anshul.finances.parse

/**
 * Reads payment notifications from UPI and wallet apps. These fill the gaps SMS leaves,
 * mostly money received by UPI into SBI, which SBI does not send an SMS for.
 * The result is held for a few minutes so the matching SMS, if one comes, wins.
 */
data class NotificationEvent(
    val dir: Dir,
    val amount: Double,
    val counterparty: String,
    /** account names or last 4 digits mentioned in the text */
    val accountHint: String,
)

object NotificationParser {
    val PACKAGES = mapOf(
        "indwin.c3.shareapp" to "Slice",
        "com.samsung.android.spay" to "Samsung Wallet",
        "com.dreamplug.androidapp" to "CRED",
        "com.google.android.apps.nbu.paisa.user" to "Google Pay",
        "com.phonepe.app" to "PhonePe",
        "net.one97.paytm" to "Paytm",
        "com.sbi.lotusintouch" to "YONO SBI",
        "com.sbi.upi" to "BHIM SBI Pay",
        "in.org.npci.upiapp" to "BHIM",
    )

    private val AMT = Regex("""(?:₹|Rs\.?|INR)\s?([\d,]+(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE)
    private val NOISE = Regex(
        """offer|cashback (?:of )?up ?to|win|reward|scratch|coupon|% off|get ₹|earn|invite|refer|bill (?:is )?due|due (?:on|in|date)|""" +
            """reminder|request(?:ed)?|collect|expir|pre-approved|loan offer|emi of|pay now|statement|autopay (?:set|scheduled)|failed|declined|pending""",
        RegexOption.IGNORE_CASE,
    )
    private val IN_WORDS = Regex("""\b(received|credited|added to|got)\b""", RegexOption.IGNORE_CASE)
    private val OUT_WORDS = Regex("""\b(paid|sent|debited|spent|payment (?:of .{0,20})?(?:successful|done|complete)|transferred)\b""", RegexOption.IGNORE_CASE)
    private val TO = Regex("""\b(?:to|at)\s+([A-Za-z][A-Za-z0-9 .&'_-]{1,40}?)(?=\s+(?:from|using|via|on|with|is|has)\b|[.,!]|$)""", RegexOption.IGNORE_CASE)
    private val FROM = Regex("""\bfrom\s+([A-Za-z][A-Za-z0-9 .&'_-]{1,40}?)(?=\s+(?:to|on|in|via|is|has)\b|[.,!]|$)""", RegexOption.IGNORE_CASE)
    private val HINTS = Regex("""\b(slice|sbi|state bank|hdfc|tata neu|roar|unity|axis|kotak|x{0,4}\d{4})\b""", RegexOption.IGNORE_CASE)

    fun parse(title: String, text: String): NotificationEvent? {
        val t = SmsParser.normalise("$title. $text")
        if (NOISE.containsMatchIn(t)) return null
        val amt = AMT.find(t)?.groupValues?.get(1)?.let { runCatching { SmsParser.amount(it) }.getOrNull() } ?: return null
        if (amt <= 0) return null
        val inM = IN_WORDS.find(t)
        val outM = OUT_WORDS.find(t)
        val dir = when {
            outM != null && (inM == null || outM.range.first < inM.range.first) -> Dir.OUT
            inM != null -> Dir.IN
            else -> return null
        }
        val who = (if (dir == Dir.OUT) TO.find(t) ?: FROM.find(t) else FROM.find(t) ?: TO.find(t))
            ?.groupValues?.get(1)?.trim().orEmpty()
        val hint = HINTS.findAll(t).joinToString(" ") { it.groupValues[1].lowercase() }
        return NotificationEvent(dir, amt, who, hint)
    }
}
