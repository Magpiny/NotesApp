package com.magpiny.notafo.data.db

import androidx.room.TypeConverter
import com.magpiny.notafo.domain.model.TaskPriority
import com.magpiny.notafo.domain.model.TaskStatus
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class Converters {
    @TypeConverter
    fun fromTaskPriority(priority: TaskPriority): String = priority.name

    @TypeConverter
    fun toTaskPriority(value: String): TaskPriority = TaskPriority.valueOf(value)

    @TypeConverter
    fun fromTaskStatus(status: TaskStatus): String = status.name

    @TypeConverter
    fun toTaskStatus(value: String): TaskStatus = TaskStatus.valueOf(value)

    @TypeConverter
    fun fromListString(list: List<String>): String = Json.encodeToString(list)

    @TypeConverter
    fun toListString(value: String): List<String> {
        if (value.isBlank()) return emptyList()
        return try {
            Json.decodeFromString(value)
        } catch (_: Exception) {
            value.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }
    }
}
