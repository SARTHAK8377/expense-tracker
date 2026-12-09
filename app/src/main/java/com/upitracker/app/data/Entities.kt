package com.upitracker.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["sourceKey"], unique = true),
        Index(value = ["timestamp"]),
        Index(value = ["reference"]),
        Index(value = ["needsReview"]),
        Index(value = ["eventId"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amountPaise: Long,
    /** [com.upitracker.app.parse.TxnType] name. */
    val type: String,
    val payeeName: String?,
    val payeeVpa: String?,
    /** [com.upitracker.app.categorize.PayeeKind] name. */
    val payeeKind: String,
    val accountLast4: String?,
    val reference: String?,
    val institution: String?,
    /** [com.upitracker.app.ingest.TxnSource] name. */
    val source: String,
    /** Identifies the original SMS/notification so re-scans never insert it twice. */
    val sourceKey: String,
    val timestamp: Long,
    val category: String,
    val note: String?,
    val needsReview: Boolean,
    val rawText: String,
    /** Who picked the category: RULE, MERCHANT, KEYWORD, AI, USER or NONE. */
    @ColumnInfo(defaultValue = "NONE") val categorySource: String = "NONE",
    /** The on-device model has already looked at this payment. */
    @ColumnInfo(defaultValue = "0") val aiChecked: Boolean = false,
    /** The on-device model's guess. Only ever a suggestion: the payment stays in review until you confirm. */
    val aiSuggestion: String? = null,
    /** Still counted in spending, but not against the budget. */
    @ColumnInfo(defaultValue = "0") val excludeFromBudget: Boolean = false,
    /** Money that moved but isn't spending ([FlowKind]); null for an ordinary payment. */
    val flow: String? = null,
    /** A refund's purchase, or the other half of a transfer between your own accounts. */
    val linkedId: Long? = null,
    /** Why auto-sort left this payment for you ([ReviewNote]), shown on its review card. */
    val reviewNote: String? = null,
    /** The event folder it's in (NSUT Fest, Diwali 2026), if any. Its category stays as it is. */
    val eventId: Long? = null,
    /**
     * You chose its event yourself (added, removed, or it was made during your live event), so
     * the phone calendar never moves it.
     */
    @ColumnInfo(defaultValue = "0") val eventPinned: Boolean = false,
)

object FlowKind {
    /** Paying a credit card bill: the card purchases were already counted. */
    const val CARD_BILL = "CARD_BILL"
    /** From one of your accounts to another. */
    const val SELF = "SELF"
    /** Money back for an earlier purchase; nets against it. */
    const val REFUND = "REFUND"
}

object ReviewNote {
    const val UNUSUAL = "UNUSUAL"
    const val UNSURE = "UNSURE"
}

val TransactionEntity.isDebit: Boolean get() = type == "DEBIT"

/**
 * What this payment adds to spending: its amount for a purchase, minus its amount for a refund
 * of one, and nothing for card bills, own transfers or money in. Every spending total uses this.
 */
val TransactionEntity.spendPaise: Long
    get() = when {
        flow == FlowKind.REFUND -> -amountPaise
        flow != null -> 0
        isDebit -> amountPaise
        else -> 0
    }

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val name: String,
    val emoji: String,
    val sortOrder: Int,
    val isDefault: Boolean,
)

/** "Always use this category for this payee". */
@Entity(tableName = "rules")
data class RuleEntity(
    @PrimaryKey val payeeKey: String,
    val category: String,
    /** Human-readable payee shown in Settings. */
    val label: String,
    /**
     * Learned because you sorted this payee the same way twice, rather than ticked "Remember
     * payee". Sorting them differently later forgets a learned rule.
     */
    @ColumnInfo(defaultValue = "0") val learned: Boolean = false,
)
