package com.shiftcal.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.shiftcal.app.domain.model.AppPreferences
import com.shiftcal.app.domain.model.CalendarEvent
import com.shiftcal.app.domain.model.NasConnectionState
import com.shiftcal.app.domain.model.NasSyncStatus
import com.shiftcal.app.domain.model.SecondaryTag
import com.shiftcal.app.domain.model.ShiftPreset
import com.shiftcal.app.domain.model.ThemeMode
import com.shiftcal.app.ui.theme.ShiftPalette
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    preferences: AppPreferences,
    presets: List<ShiftPreset>,
    secondaryTags: List<SecondaryTag>,
    recurringEvents: List<CalendarEvent>,
    nasSyncStatus: NasSyncStatus,
    onBack: () -> Unit,
    onAddPreset: () -> Unit,
    onEditPreset: (ShiftPreset) -> Unit,
    onDeletePreset: (Long) -> Unit,
    onAddRecurringEvent: () -> Unit,
    onEditRecurringEvent: (CalendarEvent) -> Unit,
    onDeleteRecurringEvent: (Long) -> Unit,
    onAddSecondaryTag: () -> Unit,
    onDeleteSecondaryTag: (SecondaryTag) -> Unit,
    onWeekStartDayChange: (DayOfWeek) -> Unit,
    onPairWithNas: (serverUrl: String, passphrase: String) -> Unit,
    onSyncNasNow: () -> Unit,
    onDisconnectNas: () -> Unit,
    onNasAutoSyncToggle: (Boolean) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorToggle: (Boolean) -> Unit,
) {
    var serverUrlInput by remember(preferences.nasServerUrl) { mutableStateOf(preferences.nasServerUrl) }
    var passphraseInput by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("CalendarS Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // 1. Self-Hosted NAS Sync (100% Private, Offline-First)
            Text("Self-Hosted NAS Sync", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Status header
                    val (statusIcon, statusColor, statusLabel) = when (nasSyncStatus.state) {
                        NasConnectionState.SYNCED -> Triple(
                            Icons.Default.CloudDone,
                            MaterialTheme.colorScheme.primary,
                            if (preferences.nasServerName.isNotBlank()) "Synced · ${preferences.nasServerName}" else "Synced with NAS",
                        )
                        NasConnectionState.SYNCING -> Triple(
                            Icons.Default.CloudSync,
                            MaterialTheme.colorScheme.primary,
                            "Syncing with NAS…",
                        )
                        NasConnectionState.OFFLINE -> Triple(
                            Icons.Default.CloudOff,
                            MaterialTheme.colorScheme.onSurfaceVariant,
                            if (nasSyncStatus.pendingChanges > 0) {
                                "Offline · ${nasSyncStatus.pendingChanges} pending"
                            } else {
                                "Offline · up to date locally"
                            },
                        )
                        NasConnectionState.AUTH_ERROR -> Triple(
                            Icons.Default.ErrorOutline,
                            MaterialTheme.colorScheme.error,
                            nasSyncStatus.message.ifBlank { "Auth error — re-pair with passphrase" },
                        )
                        NasConnectionState.NOT_CONFIGURED -> Triple(
                            Icons.Default.CloudOff,
                            MaterialTheme.colorScheme.onSurfaceVariant,
                            "Offline only (no NAS connected)",
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (nasSyncStatus.state == NasConnectionState.SYNCING) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = statusIcon,
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = statusColor,
                            )
                            if (preferences.isNasConfigured) {
                                val lastSyncedText = if (preferences.nasLastSyncAt > 0L) {
                                    val fmt = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault())
                                    val formatted = Instant.ofEpochMilli(preferences.nasLastSyncAt)
                                        .atZone(ZoneId.systemDefault())
                                        .format(fmt)
                                    "Last synced $formatted · ${preferences.nasServerUrl}"
                                } else {
                                    preferences.nasServerUrl
                                }
                                Text(
                                    text = lastSyncedText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Text(
                                    text = "All shifts and events save locally on your phone. Pair with your CalendarS Docker container on your NAS to sync over local Wi-Fi or Tailscale.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (preferences.isNasConfigured && nasSyncStatus.state != NasConnectionState.AUTH_ERROR) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onSyncNasNow,
                                enabled = nasSyncStatus.state != NasConnectionState.SYNCING,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sync Now")
                            }
                            OutlinedButton(onClick = onDisconnectNas) {
                                Icon(Icons.Default.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Disconnect")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto-sync on local network", fontWeight = FontWeight.Medium)
                                Text(
                                    "Automatically pushes edits when your NAS is reachable and works silently offline when away.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = preferences.nasAutoSync,
                                onCheckedChange = onNasAutoSyncToggle,
                            )
                        }
                    } else {
                        OutlinedTextField(
                            value = serverUrlInput,
                            onValueChange = { serverUrlInput = it },
                            label = { Text("NAS Server URL") },
                            placeholder = { Text("http://192.168.1.50:8787") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = passphraseInput,
                            onValueChange = { passphraseInput = it },
                            label = { Text("Passphrase") },
                            placeholder = { Text("CALENDARS_PASSPHRASE from Docker") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = {
                                    onPairWithNas(serverUrlInput, passphraseInput)
                                    passphraseInput = ""
                                },
                                enabled = serverUrlInput.isNotBlank() &&
                                    passphraseInput.isNotBlank() &&
                                    nasSyncStatus.state != NasConnectionState.SYNCING,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Connect & Sync")
                            }
                            if (preferences.isNasConfigured) {
                                OutlinedButton(onClick = onDisconnectNas) {
                                    Text("Disconnect")
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // 2. Shift Presets
            SectionHeader(title = "Shift Presets", actionLabel = "Add", onAction = onAddPreset)
            if (presets.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No shift presets yet. Tap Add to create your own shifts (e.g. Early, Late, Night, Day Off).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { preset ->
                        val color = ShiftPalette.colorFromArgb(preset.colorArgb)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onEditPreset(preset) },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(color)
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = preset.shortCode,
                                        color = ShiftPalette.readableOnColor(color),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(preset.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = buildString {
                                            append(preset.formattedTimeRange)
                                            if (preset.reminderEnabled) append(" · Alert ${preset.reminderMinutesBefore}m")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { onEditPreset(preset) }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit preset", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onDeletePreset(preset.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete preset", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // 2b. Recurring Events (Daily / Weekly / Monthly / Yearly)
            SectionHeader(title = "Recurring Events", actionLabel = "Add", onAction = onAddRecurringEvent)
            if (recurringEvents.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No recurring events yet. Add Daily, Weekly, Monthly, or Yearly events to auto-fill all matching dates.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    recurringEvents.forEach { ev ->
                        val color = ShiftPalette.colorFromArgb(ev.colorArgb)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onEditRecurringEvent(ev) },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(color),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ev.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "↻ ${ev.recurrenceRule.label}" +
                                            if (ev.isAllDay) " · All day" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                IconButton(onClick = { onEditRecurringEvent(ev) }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit recurring event", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onDeleteRecurringEvent(ev.eventId) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete recurring event", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // 3. Secondary Tags
            SectionHeader(title = "Secondary Tags", actionLabel = "Add Tag", onAction = onAddSecondaryTag)
            if (secondaryTags.isEmpty()) {
                Text(
                    text = "Optional extra labels you can layer on top of any shift (e.g. On-Call, Overtime).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    secondaryTags.forEach { tag ->
                        val color = ShiftPalette.colorFromArgb(tag.colorArgb)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(color),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("${tag.shortCode} · ${tag.name}", modifier = Modifier.weight(1f))
                            IconButton(onClick = { onDeleteSecondaryTag(tag) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete tag", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // 4. Display Preferences
            Text("Display", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Theme", fontWeight = FontWeight.Medium)
                val themeModes = ThemeMode.entries
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    themeModes.forEachIndexed { idx, mode ->
                        SegmentedButton(
                            selected = preferences.themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = themeModes.size),
                            label = {
                                Text(
                                    when (mode) {
                                        ThemeMode.SYSTEM -> "System"
                                        ThemeMode.LIGHT -> "Light"
                                        ThemeMode.DARK -> "Dark"
                                    },
                                )
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Week Starts On", fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = preferences.weekStartDay == DayOfWeek.MONDAY,
                        onClick = { onWeekStartDayChange(DayOfWeek.MONDAY) },
                        label = { Text("Monday") },
                    )
                    FilterChip(
                        selected = preferences.weekStartDay == DayOfWeek.SUNDAY,
                        onClick = { onWeekStartDayChange(DayOfWeek.SUNDAY) },
                        label = { Text("Sunday") },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Material You Dynamic Color", fontWeight = FontWeight.Medium)
                    Text(
                        "Match app chrome to your Android wallpaper palette (Android 12+)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = preferences.useDynamicColor,
                    onCheckedChange = onDynamicColorToggle,
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        FilledTonalButton(onClick = onAction) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(actionLabel)
        }
    }
}
