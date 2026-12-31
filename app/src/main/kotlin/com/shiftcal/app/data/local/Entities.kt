package com.shiftcal.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.shiftcal.app.domain.model.CalendarEvent
import com.shiftcal.app.domain.model.EventRecurrence
import com.shiftcal.app.domain.model.SecondaryTag
import com.shiftcal.app.domain.model.ShiftAssignment
import com.shiftcal.app.domain.model.ShiftPreset
import java.time.LocalDate
import java.util.UUID

@Entity(tableName = "shift_presets")
data class ShiftPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val syncId: String = UUID.randomUUID().toString(),
    val name: String,
    val shortCode: String,
    val colorArgb: Long,
    val startMinute: Int,
    val endMinute: Int,
    val isAllDay: Boolean,
    val isOvernight: Boolean,
    val reminderEnabled: Boolean,
    val reminderMinutesBefore: Int,
    val syncToCalendar: Boolean,
    val matchKeywordsCsv: String,
    val sortOrder: Int,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
) {
    fun toDomain(): ShiftPreset = ShiftPreset(
        id = id,
        name = name,
        shortCode = shortCode,
        colorArgb = colorArgb,
        startMinute = startMinute,
        endMinute = endMinute,
        isAllDay = isAllDay,
        isOvernight = isOvernight,
        reminderEnabled = reminderEnabled,
        reminderMinutesBefore = reminderMinutesBefore,
        syncToCalendar = syncToCalendar,
        matchKeywords = matchKeywordsCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() },
        sortOrder = sortOrder,
    )

    companion object {
        fun fromDomain(
            preset: ShiftPreset,
            syncId: String = UUID.randomUUID().toString(),
            updatedAt: Long = System.currentTimeMillis(),
            deleted: Boolean = false,
        ): ShiftPresetEntity = ShiftPresetEntity(
            id = preset.id,
            syncId = syncId,
            name = preset.name.trim(),
            shortCode = preset.shortCode.trim().take(4).uppercase(),
            colorArgb = preset.colorArgb,
            startMinute = preset.startMinute,
            endMinute = preset.endMinute,
            isAllDay = preset.isAllDay,
            isOvernight = preset.isOvernight,
            reminderEnabled = preset.reminderEnabled,
            reminderMinutesBefore = preset.reminderMinutesBefore,
            syncToCalendar = preset.syncToCalendar,
            matchKeywordsCsv = preset.matchKeywords.joinToString(",") { it.trim() },
            sortOrder = preset.sortOrder,
            updatedAt = updatedAt,
            deleted = deleted,
        )
    }
}

@Entity(tableName = "shift_assignments")
data class ShiftAssignmentEntity(
    @PrimaryKey val dateEpochDay: Long,
    val presetId: Long? = null,
    val presetSyncId: String? = null,
    val customName: String? = null,
    val customShortCode: String? = null,
    val customColorArgb: Long? = null,
    val customStartMinute: Int? = null,
    val customEndMinute: Int? = null,
    val customIsAllDay: Boolean = false,
    val customIsOvernight: Boolean = false,
    val secondaryTagName: String? = null,
    val secondaryTagCode: String? = null,
    val secondaryTagColorArgb: Long? = null,
    val notes: String = "",
    val providerEventId: Long? = null,
    val reminderEnabled: Boolean? = null,
    val reminderMinutesBefore: Int? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
) {
    fun toDomain(): ShiftAssignment = ShiftAssignment(
        date = LocalDate.ofEpochDay(dateEpochDay),
        presetId = presetId,
        customName = customName,
        customShortCode = customShortCode,
        customColorArgb = customColorArgb,
        customStartMinute = customStartMinute,
        customEndMinute = customEndMinute,
        customIsAllDay = customIsAllDay,
        customIsOvernight = customIsOvernight,
        secondaryTagName = secondaryTagName,
        secondaryTagCode = secondaryTagCode,
        secondaryTagColorArgb = secondaryTagColorArgb,
        notes = notes,
        providerEventId = providerEventId,
        reminderEnabled = reminderEnabled,
        reminderMinutesBefore = reminderMinutesBefore,
    )

    companion object {
        fun fromDomain(
            assignment: ShiftAssignment,
            presetSyncId: String? = null,
            updatedAt: Long = System.currentTimeMillis(),
            deleted: Boolean = false,
        ): ShiftAssignmentEntity = ShiftAssignmentEntity(
            dateEpochDay = assignment.date.toEpochDay(),
            presetId = assignment.presetId,
            presetSyncId = presetSyncId,
            customName = assignment.customName,
            customShortCode = assignment.customShortCode,
            customColorArgb = assignment.customColorArgb,
            customStartMinute = assignment.customStartMinute,
            customEndMinute = assignment.customEndMinute,
            customIsAllDay = assignment.customIsAllDay,
            customIsOvernight = assignment.customIsOvernight,
            secondaryTagName = assignment.secondaryTagName,
            secondaryTagCode = assignment.secondaryTagCode,
            secondaryTagColorArgb = assignment.secondaryTagColorArgb,
            notes = assignment.notes,
            providerEventId = assignment.providerEventId,
            reminderEnabled = assignment.reminderEnabled,
            reminderMinutesBefore = assignment.reminderMinutesBefore,
            updatedAt = updatedAt,
            deleted = deleted,
        )
    }
}

@Entity(tableName = "secondary_tags")
data class SecondaryTagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val syncId: String = UUID.randomUUID().toString(),
    val name: String,
    val shortCode: String,
    val colorArgb: Long,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
) {
    fun toDomain(): SecondaryTag = SecondaryTag(
        id = id,
        name = name,
        shortCode = shortCode,
        colorArgb = colorArgb,
    )

    companion object {
        fun fromDomain(
            tag: SecondaryTag,
            syncId: String = UUID.randomUUID().toString(),
            updatedAt: Long = System.currentTimeMillis(),
            deleted: Boolean = false,
        ): SecondaryTagEntity = SecondaryTagEntity(
            id = tag.id,
            syncId = syncId,
            name = tag.name.trim(),
            shortCode = tag.shortCode.trim().take(3).uppercase(),
            colorArgb = tag.colorArgb,
            updatedAt = updatedAt,
            deleted = deleted,
        )
    }
}

@Entity(tableName = "local_events")
data class LocalEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val syncId: String = UUID.randomUUID().toString(),
    val title: String,
    val description: String = "",
    val location: String = "",
    val startMillis: Long,
    val endMillis: Long,
    val isAllDay: Boolean = false,
    val colorArgb: Long = 0xFF3B82F6L,
    val reminderMinutes: Int? = null,
    val recurrenceRule: String? = null,
    val recurrenceUntilMillis: Long? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
) {
    fun toCalendarEvent(): CalendarEvent = CalendarEvent(
        eventId = id,
        calendarId = CalendarEvent.LOCAL_NAS_CALENDAR_ID,
        calendarName = "CalendarS NAS",
        accountName = "Local / NAS",
        title = title,
        description = description,
        location = location,
        startMillis = startMillis,
        endMillis = endMillis,
        isAllDay = isAllDay,
        colorArgb = colorArgb,
        reminderMinutes = reminderMinutes,
        recurrenceRule = EventRecurrence.fromWireValue(recurrenceRule),
        recurrenceUntilMillis = recurrenceUntilMillis,
    )
}
