package com.shiftcal.app.ui.month

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.WorkOutline
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shiftcal.app.domain.model.CalendarEvent
import com.shiftcal.app.domain.model.DaySchedule
import com.shiftcal.app.domain.model.EventRecurrence
import com.shiftcal.app.domain.model.SecondaryTag
import com.shiftcal.app.domain.model.ShiftPreset
import com.shiftcal.app.domain.model.ShiftTimeUtils
import com.shiftcal.app.ui.theme.LocalShiftCalDarkTheme
import com.shiftcal.app.ui.theme.ShiftPalette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Inline lower-third day agenda panel shown directly beneath the compressed Month grid
 * when a date is tapped (Samsung Calendar split-view style).
 */
@Composable
fun DayAgendaPanel(
    schedule: DaySchedule,
    presets: List<ShiftPreset>,
    secondaryTags: List<SecondaryTag>,
    onClose: () -> Unit,
    onAssignPreset: (ShiftPreset) -> Unit,
    onOpenCustomShift: () -> Unit,
    onClearShift: () -> Unit,
    onAssignTag: (name: String, code: String, colorArgb: Long) -> Unit,
    onClearTag: () -> Unit,
    onAddEventClick: () -> Unit,
    onEditEventClick: (CalendarEvent) -> Unit,
    onDeleteEventClick: (CalendarEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalShiftCalDarkTheme.current
    var showShiftPicker by remember { mutableStateOf(false) }

    val shortDateLabel = schedule.date.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
    val weekdayLabel = schedule.date.format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault()))
    val addEventLabel = schedule.date.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()))
    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()) }
    val zoneId = remember { ZoneId.systemDefault() }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
            )

            // 1. Compact Date Header Strip ("31 Dec | Thursday" + Shift toggle + Close)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = shortDateLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "|",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Text(
                        text = weekdayLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val shift = schedule.primaryShift
                    Surface(
                        shape = CircleShape,
                        color = if (showShiftPicker) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else if (shift != null) {
                            ShiftPalette.shiftBadgeContainer(shift.colorArgb, isDark)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { showShiftPicker = !showShiftPicker },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.WorkOutline,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = if (showShiftPicker) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else if (shift != null) {
                                    ShiftPalette.readableOnColor(ShiftPalette.shiftBadgeContainer(shift.colorArgb, isDark))
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            Text(
                                text = if (shift != null) shift.shortCode else "+ Shift",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (showShiftPicker) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else if (shift != null) {
                                    ShiftPalette.readableOnColor(ShiftPalette.shiftBadgeContainer(shift.colorArgb, isDark))
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }

                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close day panel",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 2. Optional inline 1-tap Shift & Tag quick picker strip
            AnimatedVisibility(
                visible = showShiftPicker,
                enter = expandVertically(tween(180)) + fadeIn(tween(150)),
                exit = shrinkVertically(tween(150)) + fadeOut(tween(120)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        presets.forEach { preset ->
                            val isSelected = schedule.primaryShift?.presetId == preset.id
                            val pColor = ShiftPalette.colorFromArgb(preset.colorArgb)
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    onAssignPreset(preset)
                                    showShiftPicker = false
                                },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(pColor),
                                    )
                                },
                                label = { Text("${preset.shortCode} · ${preset.name}", fontSize = 12.sp) },
                            )
                        }
                        FilterChip(
                            selected = false,
                            onClick = {
                                showShiftPicker = false
                                onOpenCustomShift()
                            },
                            label = { Text("Custom", fontSize = 12.sp) },
                        )
                        if (schedule.primaryShift != null) {
                            FilterChip(
                                selected = false,
                                onClick = {
                                    onClearShift()
                                    showShiftPicker = false
                                },
                                label = {
                                    Text(
                                        "Clear Shift",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                },
                            )
                        }
                    }

                    if (secondaryTags.isNotEmpty()) {
                        val currentTagCode = schedule.primaryShift?.secondaryTagCode ?: schedule.secondaryTagOnly?.shortCode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            secondaryTags.forEach { tag ->
                                val selected = currentTagCode == tag.shortCode
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        if (selected) onClearTag() else onAssignTag(tag.name, tag.shortCode, tag.colorArgb)
                                    },
                                    leadingIcon = {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(ShiftPalette.colorFromArgb(tag.colorArgb)),
                                        )
                                    },
                                    label = { Text(tag.shortCode, fontSize = 11.sp) },
                                )
                            }
                        }
                    }
                }
            }

            // 3. Scrollable Samsung-Calendar-style Agenda Rows
            AnimatedContent(
                targetState = schedule,
                transitionSpec = { fadeIn(tween(140)).togetherWith(fadeOut(tween(100))) },
                label = "dayAgendaContent",
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { day ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val shift = day.primaryShift
                    val spill = day.overnightSpilloverFromPreviousDay
                    val tagCode = shift?.secondaryTagCode ?: day.secondaryTagOnly?.shortCode
                    val tagName = shift?.secondaryTagName ?: day.secondaryTagOnly?.name
                    val tagColor = shift?.secondaryTagColorArgb ?: day.secondaryTagOnly?.colorArgb

                    // Overnight spillover from yesterday
                    if (spill != null) {
                        AgendaEntryRow(
                            leftContent = {
                                Text(
                                    text = "→${ShiftTimeUtils.formatMinute(spill.endMinute)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            barColor = ShiftPalette.colorFromArgb(spill.colorArgb),
                            title = "${spill.title} (overnight)",
                            subtitle = "Continues 00:00 – ${ShiftTimeUtils.formatMinute(spill.endMinute)}",
                            trailingBadge = null,
                            onClick = { showShiftPicker = !showShiftPicker },
                        )
                    }

                    // Assigned primary shift
                    if (shift != null) {
                        val badgeBg = ShiftPalette.shiftBadgeContainer(shift.colorArgb, isDark)
                        val badgeFg = ShiftPalette.readableOnColor(badgeBg)
                        AgendaEntryRow(
                            leftContent = {
                                if (shift.isAllDay) {
                                    Icon(
                                        imageVector = Icons.Default.WorkOutline,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    Text(
                                        text = ShiftTimeUtils.formatMinute(shift.startMinute),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            barColor = ShiftPalette.colorFromArgb(shift.colorArgb),
                            title = shift.title,
                            subtitle = buildString {
                                append("${shift.formattedTimeRange} · ${shift.formattedDuration}")
                                if (!tagName.isNullOrBlank()) append(" · $tagName")
                                if (shift.notes.isNotBlank()) append(" · ${shift.notes}")
                            },
                            trailingBadge = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(badgeBg)
                                            .padding(horizontal = 7.dp, vertical = 3.dp),
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (shift.isOvernight) {
                                                Icon(
                                                    imageVector = Icons.Default.NightsStay,
                                                    contentDescription = null,
                                                    tint = badgeFg,
                                                    modifier = Modifier.size(10.dp),
                                                )
                                                Spacer(Modifier.width(2.dp))
                                            }
                                            Text(
                                                text = shift.shortCode,
                                                color = badgeFg,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                            },
                            onClick = { showShiftPicker = !showShiftPicker },
                        )
                    } else if (!tagCode.isNullOrBlank() && tagColor != null) {
                        AgendaEntryRow(
                            leftContent = {
                                Text(
                                    text = tagCode,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = ShiftPalette.colorFromArgb(tagColor),
                                )
                            },
                            barColor = ShiftPalette.colorFromArgb(tagColor),
                            title = tagName ?: tagCode,
                            subtitle = "Secondary tag",
                            trailingBadge = null,
                            onClick = { showShiftPicker = !showShiftPicker },
                        )
                    }

                    // Events on this date
                    day.events.forEachIndexed { idx, ev ->
                        if (idx > 0 || shift != null || spill != null) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                modifier = Modifier.padding(start = 52.dp),
                            )
                        }
                        val startTimeStr = if (ev.isAllDay) {
                            null
                        } else {
                            Instant.ofEpochMilli(ev.startMillis).atZone(zoneId).format(timeFormatter)
                        }
                        val endTimeStr = if (ev.isAllDay) {
                            null
                        } else {
                            Instant.ofEpochMilli(ev.endMillis).atZone(zoneId).format(timeFormatter)
                        }
                        val subtitle = buildString {
                            if (ev.isAllDay) {
                                append("All day")
                            } else {
                                append("$startTimeStr – $endTimeStr")
                            }
                            if (ev.recurrenceRule != EventRecurrence.NONE) {
                                append(" · ↻ ${ev.recurrenceRule.label}")
                            }
                            if (ev.location.isNotBlank()) {
                                append(" · ${ev.location}")
                            }
                            if (ev.isGoogleCalendarEvent) {
                                append(" · Google")
                            }
                        }
                        AgendaEntryRow(
                            leftContent = {
                                if (startTimeStr != null) {
                                    Text(
                                        text = startTimeStr,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.CalendarToday,
                                        contentDescription = "All day",
                                        modifier = Modifier.size(17.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            barColor = ShiftPalette.colorFromArgb(ev.colorArgb),
                            title = ev.title,
                            subtitle = subtitle,
                            trailingBadge = {
                                IconButton(
                                    onClick = { onDeleteEventClick(ev) },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Delete event",
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    )
                                }
                            },
                            onClick = { onEditEventClick(ev) },
                        )
                    }

                    // Empty day state with quick 1-tap shift pills
                    if (shift == null && spill == null && day.events.isEmpty() && tagCode.isNullOrBlank()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "No shift or events scheduled",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (presets.isNotEmpty() && !showShiftPicker) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    presets.take(5).forEach { preset ->
                                        val pColor = ShiftPalette.colorFromArgb(preset.colorArgb)
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .clickable { onAssignPreset(preset) },
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(pColor),
                                                )
                                                Text(
                                                    text = preset.shortCode,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Bottom "Add event on Dec 31" Pill + Floating Circular "+" Button (Samsung Calendar style)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        width = 0.75.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onAddEventClick),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = "Add event on $addEventLabel",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shadowElevation = 5.dp,
                    border = BorderStroke(
                        width = 0.75.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    ),
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onAddEventClick),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add event",
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AgendaEntryRow(
    leftContent: @Composable () -> Unit,
    barColor: Color,
    title: String,
    subtitle: String,
    trailingBadge: (@Composable () -> Unit)?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.width(46.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            leftContent()
        }

        Box(
            modifier = Modifier
                .width(3.5.dp)
                .height(32.dp)
                .clip(CircleShape)
                .background(barColor),
        )

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (trailingBadge != null) {
            Spacer(Modifier.width(6.dp))
            trailingBadge()
        }
    }
}
