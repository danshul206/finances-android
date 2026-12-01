package `in`.anshul.finances.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface FinDao {
    // Accounts
    @Query("SELECT * FROM accounts WHERE deleted = 0 ORDER BY sort, name")
    fun accountsFlow(): Flow<List<Account>>

    @Query("SELECT * FROM accounts WHERE deleted = 0 ORDER BY sort, name")
    suspend fun accounts(): List<Account>

    @Query("SELECT * FROM accounts")
    suspend fun allAccounts(): List<Account>

    @Upsert suspend fun upsertAccounts(rows: List<Account>)

    @Query("SELECT * FROM accounts WHERE dirty = 1") suspend fun dirtyAccounts(): List<Account>
    @Query("UPDATE accounts SET dirty = 0 WHERE id = :id AND updatedAt = :stamp") suspend fun cleanAccount(id: String, stamp: Long)
    @Query("DELETE FROM accounts WHERE id = :id") suspend fun purgeAccount(id: String)

    // Transactions
    @Query("SELECT * FROM transactions WHERE deleted = 0 ORDER BY datetime DESC")
    fun txFlow(): Flow<List<Tx>>

    @Query("SELECT * FROM transactions WHERE deleted = 0")
    suspend fun txs(): List<Tx>

    @Query("SELECT * FROM transactions")
    suspend fun allTxs(): List<Tx>

    @Query("SELECT * FROM transactions WHERE deleted = 0 AND datetime BETWEEN :from AND :to")
    suspend fun txBetween(from: Long, to: Long): List<Tx>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun tx(id: String): Tx?

    @Upsert suspend fun upsertTx(rows: List<Tx>)

    @Query("SELECT * FROM transactions WHERE dirty = 1") suspend fun dirtyTx(): List<Tx>
    @Query("UPDATE transactions SET dirty = 0 WHERE id = :id AND updatedAt = :stamp") suspend fun cleanTx(id: String, stamp: Long)
    @Query("DELETE FROM transactions WHERE id = :id") suspend fun purgeTx(id: String)

    // Checkpoints
    @Query("SELECT * FROM checkpoints WHERE deleted = 0 ORDER BY datetime DESC")
    fun checkpointsFlow(): Flow<List<Checkpoint>>

    @Query("SELECT * FROM checkpoints WHERE deleted = 0")
    suspend fun checkpoints(): List<Checkpoint>

    @Query("SELECT * FROM checkpoints")
    suspend fun allCheckpoints(): List<Checkpoint>

    @Upsert suspend fun upsertCheckpoints(rows: List<Checkpoint>)

    @Query("SELECT * FROM checkpoints WHERE dirty = 1") suspend fun dirtyCheckpoints(): List<Checkpoint>
    @Query("UPDATE checkpoints SET dirty = 0 WHERE id = :id AND updatedAt = :stamp") suspend fun cleanCheckpoint(id: String, stamp: Long)
    @Query("DELETE FROM checkpoints WHERE id = :id") suspend fun purgeCheckpoint(id: String)

    // Todos
    @Query("SELECT * FROM todos WHERE deleted = 0 ORDER BY due, title")
    fun todosFlow(): Flow<List<Todo>>

    @Query("SELECT * FROM todos WHERE deleted = 0 ORDER BY due, title")
    suspend fun todos(): List<Todo>

    @Query("SELECT * FROM todos")
    suspend fun allTodos(): List<Todo>

    @Upsert suspend fun upsertTodos(rows: List<Todo>)

    @Query("SELECT * FROM todos WHERE dirty = 1") suspend fun dirtyTodos(): List<Todo>
    @Query("UPDATE todos SET dirty = 0 WHERE id = :id AND updatedAt = :stamp") suspend fun cleanTodo(id: String, stamp: Long)
    @Query("DELETE FROM todos WHERE id = :id") suspend fun purgeTodo(id: String)

    // Budgets
    @Query("SELECT * FROM budgets WHERE deleted = 0 ORDER BY category")
    fun budgetsFlow(): Flow<List<Budget>>

    @Query("SELECT * FROM budgets WHERE deleted = 0")
    suspend fun budgets(): List<Budget>

    @Query("SELECT * FROM budgets")
    suspend fun allBudgets(): List<Budget>

    @Upsert suspend fun upsertBudgets(rows: List<Budget>)

    @Query("SELECT * FROM budgets WHERE dirty = 1") suspend fun dirtyBudgets(): List<Budget>
    @Query("UPDATE budgets SET dirty = 0 WHERE id = :id AND updatedAt = :stamp") suspend fun cleanBudget(id: String, stamp: Long)
    @Query("DELETE FROM budgets WHERE id = :id") suspend fun purgeBudget(id: String)

    // Rules
    @Query("SELECT * FROM rules WHERE deleted = 0")
    suspend fun rules(): List<Rule>

    @Query("SELECT * FROM rules")
    suspend fun allRules(): List<Rule>

    @Upsert suspend fun upsertRules(rows: List<Rule>)

    @Query("SELECT * FROM rules WHERE dirty = 1") suspend fun dirtyRules(): List<Rule>
    @Query("UPDATE rules SET dirty = 0 WHERE id = :id AND updatedAt = :stamp") suspend fun cleanRule(id: String, stamp: Long)
    @Query("DELETE FROM rules WHERE id = :id") suspend fun purgeRule(id: String)

    // Settings
    @Query("SELECT * FROM settings WHERE deleted = 0")
    fun settingsFlow(): Flow<List<Setting>>

    @Query("SELECT * FROM settings WHERE deleted = 0")
    suspend fun settings(): List<Setting>

    @Query("SELECT * FROM settings")
    suspend fun allSettings(): List<Setting>

    @Upsert suspend fun upsertSettings(rows: List<Setting>)

    @Query("SELECT * FROM settings WHERE dirty = 1") suspend fun dirtySettings(): List<Setting>
    @Query("UPDATE settings SET dirty = 0 WHERE id = :id AND updatedAt = :stamp") suspend fun cleanSetting(id: String, stamp: Long)
    @Query("DELETE FROM settings WHERE id = :id") suspend fun purgeSetting(id: String)

    // Loans
    @Query("SELECT * FROM loans WHERE deleted = 0") fun loansFlow(): Flow<List<Loan>>
    @Query("SELECT * FROM loans WHERE deleted = 0") suspend fun loans(): List<Loan>
    @Query("SELECT * FROM loans") suspend fun allLoans(): List<Loan>
    @Upsert suspend fun upsertLoans(rows: List<Loan>)
    @Query("SELECT * FROM loans WHERE dirty = 1") suspend fun dirtyLoans(): List<Loan>
    @Query("UPDATE loans SET dirty = 0 WHERE id = :id AND updatedAt = :stamp") suspend fun cleanLoan(id: String, stamp: Long)
    @Query("DELETE FROM loans WHERE id = :id") suspend fun purgeLoan(id: String)

    // Goals
    @Query("SELECT * FROM goals WHERE deleted = 0 ORDER BY done, targetDate, name") fun goalsFlow(): Flow<List<Goal>>
    @Query("SELECT * FROM goals") suspend fun allGoals(): List<Goal>
    @Upsert suspend fun upsertGoals(rows: List<Goal>)
    @Query("SELECT * FROM goals WHERE dirty = 1") suspend fun dirtyGoals(): List<Goal>
    @Query("UPDATE goals SET dirty = 0 WHERE id = :id AND updatedAt = :stamp") suspend fun cleanGoal(id: String, stamp: Long)
    @Query("DELETE FROM goals WHERE id = :id") suspend fun purgeGoal(id: String)

    // Subscriptions
    @Query("SELECT * FROM subscriptions WHERE deleted = 0 ORDER BY nextDue, name") fun subsFlow(): Flow<List<Sub>>
    @Query("SELECT * FROM subscriptions WHERE deleted = 0") suspend fun subs(): List<Sub>
    @Query("SELECT * FROM subscriptions") suspend fun allSubs(): List<Sub>
    @Upsert suspend fun upsertSubs(rows: List<Sub>)
    @Query("SELECT * FROM subscriptions WHERE dirty = 1") suspend fun dirtySubs(): List<Sub>
    @Query("UPDATE subscriptions SET dirty = 0 WHERE id = :id AND updatedAt = :stamp") suspend fun cleanSub(id: String, stamp: Long)
    @Query("DELETE FROM subscriptions WHERE id = :id") suspend fun purgeSub(id: String)

    // Reserves
    @Query("SELECT * FROM reserves WHERE deleted = 0 ORDER BY due, purpose") fun reservesFlow(): Flow<List<Reserve>>
    @Query("SELECT * FROM reserves WHERE deleted = 0") suspend fun reserves(): List<Reserve>
    @Query("SELECT * FROM reserves") suspend fun allReserves(): List<Reserve>
    @Upsert suspend fun upsertReserves(rows: List<Reserve>)
    @Query("SELECT * FROM reserves WHERE dirty = 1") suspend fun dirtyReserves(): List<Reserve>
    @Query("UPDATE reserves SET dirty = 0 WHERE id = :id AND updatedAt = :stamp") suspend fun cleanReserve(id: String, stamp: Long)
    @Query("DELETE FROM reserves WHERE id = :id") suspend fun purgeReserve(id: String)

    // Captures
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCapture(c: Capture): Long

    @Update suspend fun updateCapture(c: Capture)

    @Query("SELECT COUNT(*) FROM captures WHERE hash = :hash")
    suspend fun captureCount(hash: String): Int

    @Query("SELECT * FROM captures ORDER BY time DESC LIMIT 400")
    fun capturesFlow(): Flow<List<Capture>>

    @Query("SELECT * FROM captures WHERE status = 'pending' ORDER BY time")
    suspend fun pendingCaptures(): List<Capture>

    @Query("DELETE FROM captures WHERE time < :before AND status != 'unknown'")
    suspend fun trimCaptures(before: Long)

    @Query("DELETE FROM captures WHERE source = 'sms' AND status IN ('ignored', 'unknown')")
    suspend fun forgetSkippedSms()
}

/** Adds kept-aside money and the pay-from account of a to-do, keeping everything already on the phone. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `reserves` (`id` TEXT NOT NULL, `account` TEXT NOT NULL, `amount` REAL NOT NULL, " +
                "`purpose` TEXT NOT NULL, `target` TEXT NOT NULL, `todoId` TEXT NOT NULL, `due` TEXT NOT NULL, `done` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, `dirty` INTEGER NOT NULL, `deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        db.execSQL("ALTER TABLE `todos` ADD COLUMN `payFrom` TEXT NOT NULL DEFAULT ''")
    }
}

@Database(
    entities = [
        Account::class, Tx::class, Checkpoint::class, Todo::class, Budget::class, Rule::class, Setting::class, Capture::class,
        Loan::class, Goal::class, Sub::class, Reserve::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): FinDao

    companion object {
        @Volatile private var instance: AppDb? = null
        fun get(context: Context): AppDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDb::class.java, "finances.db")
                .addMigrations(MIGRATION_2_3)
                .fallbackToDestructiveMigration()
                .build().also { instance = it }
        }
    }
}
