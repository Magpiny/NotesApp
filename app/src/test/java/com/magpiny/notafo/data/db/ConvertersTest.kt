package com.magpiny.notafo.data.db

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ConvertersTest {

    private val converters = Converters()

    @Test
    fun `listString serialization should preserve items with commas`() {
        val original = listOf("work,project", "personal", "urgent,task")
        val serialized = converters.fromListString(original)
        val deserialized = converters.toListString(serialized)

        deserialized.shouldBe(original)
    }

    @Test
    fun `toListString should fallback to comma splitting for legacy plain strings`() {
        val legacyData = "work, personal, urgent"
        val deserialized = converters.toListString(legacyData)

        deserialized.shouldBe(listOf("work", "personal", "urgent"))
    }

    @Test
    fun `toListString should handle blank strings gracefully`() {
        converters.toListString("   ").shouldBe(emptyList())
    }
}
