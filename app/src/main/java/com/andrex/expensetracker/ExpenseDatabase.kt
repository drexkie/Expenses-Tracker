package com.andrex.expensetracker

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

internal const val KEY_MIGRATED_ROOM = "migrated_to_room_v1"

@Entity(tableName = "expenses", indices = [Index(value = ["timestamp"])])
data class ExpenseEntity(
    @PrimaryKey val id: Long,
    val title: String,
    val amount: Double,
    val category: String,
    val timestamp: Long,
    val isIncome: Boolean
)

@Entity(tableName = "ledger_meta")
data class LedgerMetaEntity(
    @PrimaryKey val id: Int = 1,
    val totalBalance: Double = 0.0,
    val dailyDeduction: Double = 0.0,
    val monthlyBudget: Double = 0.0,
    val isDarkMode: Boolean = true,
    val lastDeductDay: String? = null,
    val seededFromPrefs: Boolean = false
)

@Entity(tableName = "category_budgets")
data class CategoryBudgetEntity(
    @PrimaryKey val category: String,
    val limitAmount: Double
)

@Entity(tableName = "recurring_bills")
data class RecurringBillEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val amount: Double,
    val category: String,
    val frequency: String,
    val nextDueEpochDay: Long,
    val enabled: Boolean = true,
    @ColumnInfo(defaultValue = "0") val durationMonths: Int = 0,
    @ColumnInfo(defaultValue = "0") val paidCount: Int = 0,
    @ColumnInfo(defaultValue = "1") val autoListMonthly: Boolean = true,
    @ColumnInfo(defaultValue = "0") val anchorEpochDay: Long = 0L
)

internal fun ExpenseEntity.toExpenseLog(): ExpenseLog =
    ExpenseLog(id, title, amount, category, timestamp, isIncome)

internal fun ExpenseLog.toEntity(): ExpenseEntity =
    ExpenseEntity(id, title, amount, category, timestamp, isIncome)

internal fun RecurringBillEntity.toModel(): RecurringBill = RecurringBill(
    id = id,
    title = title,
    amount = amount,
    category = category,
    frequency = runCatching { RecurringFrequency.valueOf(frequency) }.getOrDefault(RecurringFrequency.MONTHLY),
    nextDueEpochDay = nextDueEpochDay,
    enabled = enabled,
    durationMonths = durationMonths.coerceAtLeast(0),
    paidCount = paidCount.coerceAtLeast(0),
    autoListMonthly = autoListMonthly,
    anchorEpochDay = if (anchorEpochDay > 0L) anchorEpochDay else nextDueEpochDay
)

internal fun RecurringBill.toEntity(): RecurringBillEntity = RecurringBillEntity(
    id = id,
    title = title,
    amount = amount,
    category = category,
    frequency = frequency.name,
    nextDueEpochDay = nextDueEpochDay,
    enabled = enabled,
    durationMonths = durationMonths.coerceAtLeast(0),
    paidCount = paidCount.coerceAtLeast(0),
    autoListMonthly = autoListMonthly,
    anchorEpochDay = if (anchorEpochDay > 0L) anchorEpochDay else nextDueEpochDay
)

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expenses ORDER BY timestamp DESC, id DESC")
    fun observeAll(): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses ORDER BY timestamp DESC, id DESC")
    fun getAllBlocking(): List<ExpenseEntity>

    @Query("SELECT * FROM expenses WHERE id = :id LIMIT 1")
    fun getByIdBlocking(id: Long): ExpenseEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: ExpenseEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(items: List<ExpenseEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllReplace(items: List<ExpenseEntity>)

    @Update
    suspend fun update(item: ExpenseEntity)

    @Query("DELETE FROM expenses WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM expenses")
    suspend fun deleteAll()
}

@Dao
interface LedgerMetaDao {
    @Query("SELECT * FROM ledger_meta WHERE id = 1")
    fun observeMeta(): Flow<LedgerMetaEntity?>

    @Query("SELECT * FROM ledger_meta WHERE id = 1")
    fun getMetaBlocking(): LedgerMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(meta: LedgerMetaEntity)
}

@Dao
interface CategoryBudgetDao {
    @Query("SELECT * FROM category_budgets")
    fun observeAll(): Flow<List<CategoryBudgetEntity>>

    @Query("SELECT * FROM category_budgets")
    fun getAllBlocking(): List<CategoryBudgetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: CategoryBudgetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<CategoryBudgetEntity>)

    @Query("DELETE FROM category_budgets WHERE category = :category")
    suspend fun deleteByCategory(category: String)

    @Query("DELETE FROM category_budgets")
    suspend fun deleteAll()
}

@Dao
interface RecurringBillDao {
    @Query("SELECT * FROM recurring_bills ORDER BY nextDueEpochDay ASC, id ASC")
    fun observeAll(): Flow<List<RecurringBillEntity>>

    @Query("SELECT * FROM recurring_bills ORDER BY nextDueEpochDay ASC, id ASC")
    fun getAllBlocking(): List<RecurringBillEntity>

    @Query("SELECT * FROM recurring_bills WHERE enabled = 1")
    suspend fun getEnabled(): List<RecurringBillEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: RecurringBillEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<RecurringBillEntity>)

    @Query("DELETE FROM recurring_bills WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM recurring_bills")
    suspend fun deleteAll()
}

@Database(
    entities = [
        ExpenseEntity::class,
        LedgerMetaEntity::class,
        CategoryBudgetEntity::class,
        RecurringBillEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class ExpenseDatabase : RoomDatabase() {
    abstract fun expenseDao(): ExpenseDao
    abstract fun ledgerMetaDao(): LedgerMetaDao
    abstract fun categoryBudgetDao(): CategoryBudgetDao
    abstract fun recurringBillDao(): RecurringBillDao

    companion object {
        @Volatile
        private var instance: ExpenseDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `ledger_meta` (
                        `id` INTEGER NOT NULL PRIMARY KEY,
                        `totalBalance` REAL NOT NULL,
                        `dailyDeduction` REAL NOT NULL,
                        `monthlyBudget` REAL NOT NULL,
                        `isDarkMode` INTEGER NOT NULL,
                        `lastDeductDay` TEXT,
                        `seededFromPrefs` INTEGER NOT NULL
                    )"""
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `category_budgets` (
                        `category` TEXT NOT NULL PRIMARY KEY,
                        `limitAmount` REAL NOT NULL
                    )"""
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `recurring_bills` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `amount` REAL NOT NULL,
                        `category` TEXT NOT NULL,
                        `frequency` TEXT NOT NULL,
                        `nextDueEpochDay` INTEGER NOT NULL,
                        `enabled` INTEGER NOT NULL
                    )"""
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `recurring_bills` ADD COLUMN `durationMonths` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `recurring_bills` ADD COLUMN `paidCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `recurring_bills` ADD COLUMN `autoListMonthly` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `recurring_bills` ADD COLUMN `anchorEpochDay` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `recurring_bills` SET `anchorEpochDay` = `nextDueEpochDay` WHERE `anchorEpochDay` = 0")
            }
        }

        fun getInstance(context: Context): ExpenseDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ExpenseDatabase::class.java,
                    "expense_tracker.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { instance = it }
            }
    }
}
