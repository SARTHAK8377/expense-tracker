package com.upitracker.app.categorize

data class DefaultCategory(val name: String, val emoji: String)

object Categories {
    const val MISC = "Miscellaneous"
    /** Credits (refunds, money received). Never counted as spending. */
    const val MONEY_IN = "Money In"
    /** Money to people (friends, family). Never a shop's category. */
    const val PERSONAL = "Personal Transfers"

    val defaults = listOf(
        DefaultCategory("Food", "🍔"),
        DefaultCategory("Groceries", "🛒"),
        DefaultCategory("Shopping", "🛍️"),
        DefaultCategory("Travel", "🚕"),
        DefaultCategory("Fuel", "⛽"),
        DefaultCategory("Bills & Recharge", "💡"),
        DefaultCategory("Rent", "🏠"),
        DefaultCategory("Health", "💊"),
        DefaultCategory("Entertainment", "🎬"),
        DefaultCategory("Education", "📚"),
        DefaultCategory("Investments", "📈"),
        DefaultCategory(PERSONAL, "👥"),
        DefaultCategory(MISC, "📦"),
    )
}
