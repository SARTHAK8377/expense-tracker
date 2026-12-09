package com.upitracker.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TransactionEntity::class, CategoryEntity::class, RuleEntity::class,
        BudgetPlanEntity::class, CategoryBudgetEntity::class, BudgetAdjustmentEntity::class, BudgetExclusionEntity::class,
        RecurringEntity::class, GoalEntity::class, CoachTipEntity::class,
        EventEntity::class, YearlyDateEntity::class,
    ],
    version = 7,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun transactionDao(): TransactionDao
    abstract fun categoryDao(): CategoryDao
    abstract fun ruleDao(): RuleDao
    abstract fun budgetDao(): BudgetDao
    abstract fun recurringDao(): RecurringDao
    abstract fun goalDao(): GoalDao
    abstract fun coachTipDao(): CoachTipDao
    abstract fun eventDao(): EventDao

    companion object {
        /** v2: on-device AI (who picked the category, and whether the model has seen it). */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN categorySource TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("ALTER TABLE transactions ADD COLUMN aiChecked INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v3: the model only suggests. Its earlier auto-tags become suggestions and go back to
         * review (a 1.5B model was wrong too often to file payments by itself).
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN aiSuggestion TEXT")
                db.execSQL(
                    """UPDATE transactions SET aiSuggestion = category, category = 'Miscellaneous',
                       needsReview = 1, categorySource = 'NONE' WHERE categorySource = 'AI'""",
                )
            }
        }

        /** v4: budgets, budget exclusions, recurring payments, goals and coach tips. SQL copied from schemas/4.json. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN excludeFromBudget INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS `budget_plan` (`effectiveMonth` TEXT NOT NULL, `totalPaise` INTEGER NOT NULL, PRIMARY KEY(`effectiveMonth`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `category_budget` (`category` TEXT NOT NULL, `amountPaise` INTEGER NOT NULL, PRIMARY KEY(`category`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `budget_adjustment` (`targetMonth` TEXT NOT NULL, `sourceMonth` TEXT NOT NULL, `amountPaise` INTEGER NOT NULL, PRIMARY KEY(`targetMonth`, `sourceMonth`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `budget_exclusion` (`payeeKey` TEXT NOT NULL, `label` TEXT NOT NULL, PRIMARY KEY(`payeeKey`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `recurring` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `payeeKey` TEXT NOT NULL, `label` TEXT NOT NULL, `category` TEXT NOT NULL, `amountPaise` INTEGER NOT NULL, `cadence` TEXT NOT NULL, `anchorDay` INTEGER NOT NULL, `status` TEXT NOT NULL, `nextDue` TEXT NOT NULL, `remindDaysBefore` INTEGER NOT NULL, `lastPaidOn` TEXT)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_recurring_payeeKey` ON `recurring` (`payeeKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `goal` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `emoji` TEXT NOT NULL, `targetPaise` INTEGER NOT NULL, `savedPaise` INTEGER NOT NULL, `deadline` TEXT, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `coach_tip` (`key` TEXT NOT NULL, `template` TEXT NOT NULL, `text` TEXT, `dismissed` INTEGER NOT NULL, PRIMARY KEY(`key`))")
            }
        }

        /** v5: card bills, own transfers and refunds (not spending), and auto-sort's "left for you" note. */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN flow TEXT")
                db.execSQL("ALTER TABLE transactions ADD COLUMN linkedId INTEGER")
                db.execSQL("ALTER TABLE transactions ADD COLUMN reviewNote TEXT")
            }
        }

        /** v6: payees remembered because you sorted them the same way twice ("learned"). */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rules ADD COLUMN learned INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v7: events (folders of payments, live events, calendar and yearly occasions). SQL as in schemas/7.json. */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `event` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`emoji` TEXT NOT NULL, `startMillis` INTEGER NOT NULL, `endMillis` INTEGER, `occasion` TEXT, " +
                        "`countsTowardBudget` INTEGER NOT NULL DEFAULT 1, `source` TEXT NOT NULL, `calendarKey` TEXT, " +
                        "`allDay` INTEGER NOT NULL, `hidden` INTEGER NOT NULL DEFAULT 0)",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_event_calendarKey` ON `event` (`calendarKey`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `yearly_date` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`emoji` TEXT NOT NULL, `month` INTEGER NOT NULL, `day` INTEGER NOT NULL, `days` INTEGER NOT NULL)",
                )
                db.execSQL("ALTER TABLE transactions ADD COLUMN eventId INTEGER")
                db.execSQL("ALTER TABLE transactions ADD COLUMN eventPinned INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_eventId` ON `transactions` (`eventId`)")
            }
        }

        /**
         * A refund nets against its purchase, so it must stay in the purchase's category, budget
         * and event: whenever you re-sort, exclude or move a purchase (by any route), its refunds follow.
         */
        private val refundsFollowPurchase = object : RoomDatabase.Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TRIGGER IF EXISTS refunds_follow_purchase") // v1, before events
                db.execSQL(
                    """CREATE TRIGGER IF NOT EXISTS refunds_follow_purchase_v2
                       AFTER UPDATE OF category, excludeFromBudget, eventId, eventPinned ON transactions WHEN NEW.flow IS NULL
                       BEGIN
                         UPDATE transactions SET category = NEW.category, excludeFromBudget = NEW.excludeFromBudget,
                           eventId = NEW.eventId, eventPinned = NEW.eventPinned
                         WHERE flow = 'REFUND' AND linkedId = NEW.id;
                       END""",
                )
            }
        }

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "expenses.db")
                .addCallback(refundsFollowPurchase)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .build()
    }
}
