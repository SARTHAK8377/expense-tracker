package com.upitracker.app.llm

import com.upitracker.app.categorize.Categories
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmPromptTest {

    private val cats = Categories.defaults.map { it.name } + "Pets"

    @Test fun exactAnswer() = assertEquals("Health", LlmPrompt.parseReply("Health", cats))

    @Test fun caseAndPunctuation() = assertEquals("Bills & Recharge", LlmPrompt.parseReply("  **bills & recharge.**\n", cats))

    @Test fun prefixedAnswer() = assertEquals("Food", LlmPrompt.parseReply("Category: Food", cats))

    @Test fun customCategory() = assertEquals("Pets", LlmPrompt.parseReply("Pets", cats))

    @Test fun shortSentence() = assertEquals("Fuel", LlmPrompt.parseReply("This looks like Fuel.", cats))

    @Test fun unknownIsNull() = assertNull(LlmPrompt.parseReply("Unknown", cats))

    @Test fun unsureWithAGuessIsNull() = assertNull(LlmPrompt.parseReply("Unknown, maybe Food", cats))

    @Test fun miscIsNeverAnAnswer() = assertNull(LlmPrompt.parseReply("Miscellaneous", cats))

    @Test fun twoCategoriesIsNull() = assertNull(LlmPrompt.parseReply("Food or Groceries", cats))

    @Test fun inventedCategoryIsNull() = assertNull(LlmPrompt.parseReply("Clothing", cats))

    @Test fun emptyIsNull() = assertNull(LlmPrompt.parseReply("  \n ", cats))

    @Test fun promptListsOnlyAnswerableCategories() {
        val system = LlmPrompt.systemInstruction(cats)
        assertTrue(system.contains("Groceries"))
        assertTrue(system.contains("Pets"))
        assertFalse(system.contains(Categories.MISC))
    }

    @Test fun kindReplies() {
        assertEquals(true, LlmPrompt.parseKind("Business"))
        assertEquals(false, LlmPrompt.parseKind(" person.\n"))
        assertNull(LlmPrompt.parseKind("Person or Business"))
        assertNull(LlmPrompt.parseKind("I think it's a shop"))
    }

    @Test fun examplesOnlyUseExistingCategories() {
        val few = listOf("Food", "Travel", Categories.MISC)
        val answers = LlmPrompt.payeeExamples(few).map { it.second }.toSet()
        assertTrue(answers.all { it == "Unknown" || it in few })
        assertTrue("Food" in answers)
    }

    @Test fun payeePromptSkipsMissingFields() {
        val p = LlmPrompt.forPayee("SRI BALAJI AGENCIES", null)
        assertTrue(p.contains("SRI BALAJI AGENCIES"))
        assertFalse(p.contains("UPI ID"))
    }
}
