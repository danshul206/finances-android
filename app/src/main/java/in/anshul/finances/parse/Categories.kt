package `in`.anshul.finances.parse

object Categories {
    val SPENDING = listOf(
        "Groceries and fuel", "Food outside", "Bills", "Subscriptions", "Shopping", "Games", "Health",
        "Personal care", "Travel", "Family and friends", "Cash", "Fees and charges", "Other",
    )
    val INCOME = listOf("Salary", "Freelance", "Refund", "Cashback", "Other income")

    /** Fixed costs. They are left out of the daily safe-to-spend figure. */
    val FIXED = setOf("Bills", "Subscriptions")

    private val BUILT_IN = listOf(
        "valve|steam|razer|discord|epic games|playstation|xbox|riot|garena|krafton|bgmi" to "Games",
        "filling|petrol|fuel|hpcl|bpcl|indian oil|iocl|kisan sewa|nayara|shell" to "Groceries and fuel",
        "kariyana|kirana|general s|grocery|mart\\b|store|bigbasket|blinkit|zepto|dmart|instamart|vegetable|sabzi|dairy|milk" to "Groceries and fuel",
        "sweet|rooster|cafe|hotel|restaurant|dhaba|bhand|pizza|zomato|swiggy|bakery|mishthan|burger|kfc|domino|chai|tea stall" to "Food outside",
        "openai|anthropic|claude|google ?play|googleplay|netflix|spotify|youtube|prime video|hotstar|jiocinema|apple\\.com" to "Subscriptions",
        "electricity|bsnl|airtel|jio|broadband|wifi|recharge|vodafone|\\bvi\\b|water bill|gas bill|lpg" to "Bills",
        "medical|pharma|chemist|hospital|clinic|apollo|1mg|netmeds|diagnostic|lab" to "Health",
        "saloon|salon|barber|parlour|parlor" to "Personal care",
        "amazon|flipkart|myntra|meesho|ajio|nykaa|croma|reliance digital|decathlon" to "Shopping",
        "irctc|railway|uber|ola|rapido|redbus|makemytrip|goibibo|indigo|airline|metro|toll|fastag" to "Travel",
    ).map { (p, c) -> Regex(p, RegexOption.IGNORE_CASE) to c }

    fun guess(merchant: String): String? = BUILT_IN.firstOrNull { it.first.containsMatchIn(merchant) }?.second
}
