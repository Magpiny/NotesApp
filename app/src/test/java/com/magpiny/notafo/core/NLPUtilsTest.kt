package com.magpiny.notafo.core

import com.magpiny.notafo.domain.model.TaskPriority
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

class NLPUtilsTest {

    @Test
    fun `parseQuickAdd should parse priority tags correctly`() {
        val result = NLPUtils.parseQuickAdd("Buy groceries !urgent")
        result.title.shouldBe("Buy groceries")
        result.priority.shouldBe(TaskPriority.URGENT)
    }

    @Test
    fun `parseQuickAdd should parse hashtags as labels`() {
        val result = NLPUtils.parseQuickAdd("Finish report #work #urgent")
        result.title.shouldBe("Finish report")
        result.labels.shouldBe(listOf("work", "urgent"))
    }

    @Test
    fun `parseQuickAdd should parse today and tomorrow dates`() {
        val todayResult = NLPUtils.parseQuickAdd("Call mom today")
        todayResult.title.shouldBe("Call mom")
        todayResult.dueDate.shouldNotBe(null)

        val tomorrowResult = NLPUtils.parseQuickAdd("Submit assignment tomorrow")
        tomorrowResult.title.shouldBe("Submit assignment")
        tomorrowResult.dueDate.shouldNotBe(null)
    }

    @Test
    fun `parseQuickAdd with empty input should fallback to default title`() {
        val result = NLPUtils.parseQuickAdd("   ")
        result.title.shouldBe("New Task")
        result.priority.shouldBe(TaskPriority.MEDIUM)
    }
}
