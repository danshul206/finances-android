package `in`.anshul.finances.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Every synced row carries updatedAt (ms), dirty (changed here, not yet in the sheet)
 * and deleted (removed here, the sheet row is removed on the next sync).
 */

@Entity(tableName = "accounts")
data class Account(
    @PrimaryKey val id: String,
    val name: String,
    /** bank, card, loan, cash, receivable */
    val type: String,
    val last4: String = "",
    val creditLimit: Double? = null,
    val sort: Int = 0,
    val archived: Boolean = false,
    val updatedAt: Long = 0,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
)

@Entity(tableName = "transactions", indices = [Index("datetime")])
data class Tx(
    @PrimaryKey val id: String,
    val datetime: Long,
    val amount: Double,
    val fromAccount: String = "",
    val toAccount: String = "",
    /** expense, income, transfer, card_payment, emi, borrow, fee, refund, cashback */
    val kind: String,
    val merchant: String = "",
    val category: String = "",
    val note: String = "",
    /** sms, notification, manual, sms-import */
    val source: String = "manual",
    val ref: String = "",
    val updatedAt: Long = 0,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
    /** Logged automatically and worth a look (category unknown, account guessed). Phone only. */
    val needsReview: Boolean = false,
    /** The other side of a transfer is a guess. A later matching message can replace it. Phone only. */
    val guessed: Boolean = false,
)

@Entity(tableName = "checkpoints")
data class Checkpoint(
    @PrimaryKey val id: String,
    val account: String,
    val datetime: Long,
    /** Signed: money you have is positive, money you owe is negative. */
    val balance: Double,
    val source: String = "manual",
    val note: String = "",
    val updatedAt: Long = 0,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
)

@Entity(tableName = "todos")
data class Todo(
    @PrimaryKey val id: String,
    /** yyyy-MM-dd */
    val due: String,
    val title: String,
    val amount: Double? = null,
    val account: String = "",
    val note: String = "",
    /** none or monthly */
    val repeat: String = "none",
    val done: Boolean = false,
    val updatedAt: Long = 0,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
    /** The account the money for this to-do comes from, when it is a payment. */
    val payFrom: String = "",
)

@Entity(tableName = "budgets")
data class Budget(
    @PrimaryKey val id: String,
    val category: String,
    val monthlyLimit: Double,
    val updatedAt: Long = 0,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
)

/** Learned merchant categories: if the merchant contains [match], use [category]. */
@Entity(tableName = "rules")
data class Rule(
    @PrimaryKey val id: String,
    val match: String,
    val category: String,
    val kind: String = "expense",
    val updatedAt: Long = 0,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
)

@Entity(tableName = "settings")
data class Setting(
    @PrimaryKey val id: String,
    val value: String,
    val updatedAt: Long = 0,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
)

/** A message or notification the app looked at. Phone only, never synced. */
@Entity(tableName = "captures", indices = [Index(value = ["hash"], unique = true), Index("time")])
data class Capture(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val hash: String,
    val time: Long,
    /** sms or notification */
    val source: String,
    val sender: String,
    /** logged, duplicate, merged, ignored, unknown, pending */
    val status: String,
    val summary: String = "",
    /** Kept only for messages the app did not understand, so you can check them. */
    val body: String = "",
    val amount: Double? = null,
    val direction: String = "",
    val counterparty: String = "",
    val accountHint: String = "",
    val txId: String = "",
)

/** Extra details for a loan or card account, used by the debt planner. [id] is the account id. */
@Entity(tableName = "loans")
data class Loan(
    @PrimaryKey val id: String,
    /** Annual interest rate, in percent. */
    val rate: Double = 0.0,
    /** Usual monthly payment. */
    val emi: Double = 0.0,
    val emiDay: Int = 5,
    /** Known future payments, "yyyy-MM:amount|yyyy-MM:amount". Overrides [emi] for those months. */
    val schedule: String = "",
    /** "principal" when the account balance is what you would pay to close today, "repayment" when it is the sum of EMIs left. */
    val balanceIs: String = "principal",
    val note: String = "",
    val updatedAt: Long = 0,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
)

@Entity(tableName = "goals")
data class Goal(
    @PrimaryKey val id: String,
    val name: String,
    val target: Double,
    val saved: Double = 0.0,
    /** yyyy-MM-dd, optional */
    val targetDate: String = "",
    val note: String = "",
    val done: Boolean = false,
    val updatedAt: Long = 0,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
)

@Entity(tableName = "subscriptions")
data class Sub(
    @PrimaryKey val id: String,
    val name: String,
    /** Text in the merchant name that identifies this subscription. */
    val match: String,
    val amount: Double,
    /** monthly or yearly */
    val cycle: String = "monthly",
    /** yyyy-MM-dd */
    val nextDue: String = "",
    val account: String = "",
    /** false marks a suggestion you said is not a subscription, or one you cancelled. */
    val active: Boolean = true,
    val updatedAt: Long = 0,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
)

/**
 * Money kept aside inside an account for one purpose, such as an EMI. It still counts in the account's
 * balance, but not in what is free to spend. It ends when the payment it was kept for goes out.
 */
@Entity(tableName = "reserves")
data class Reserve(
    @PrimaryKey val id: String,
    /** Where the money sits. */
    val account: String,
    val amount: Double,
    val purpose: String = "",
    /** The loan or card account the money will be paid to, if any. A payment to it ends the reserve. */
    val target: String = "",
    /** The to-do the money is for, if any. Ticking it ends the reserve. */
    val todoId: String = "",
    /** yyyy-MM-dd, when the money is needed. */
    val due: String = "",
    val done: Boolean = false,
    val updatedAt: Long = 0,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
)
