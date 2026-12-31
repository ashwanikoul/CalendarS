package com.shiftcal.app.ui.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.OpenInBrowser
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.shiftcal.app.domain.model.AppPreferences
import com.shiftcal.app.domain.model.CalendarEvent
import com.shiftcal.app.domain.model.DeviceCalendar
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: AppPreferences,
    presets: List<ShiftPreset>,
    secondaryTags: List<SecondaryTag>,
    recurringEvents: List<CalendarEvent>,
    nasSyncStatus: NasSyncStatus,
    deviceCalendars: List<DeviceCalendar>,
    hasCalendarPermission: Boolean,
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
    onPairWithNas: (lanUrl: String, tailscaleUrl: String, passphrase: String) -> Unit,
    onSyncNasNow: (lanUrl: String, tailscaleUrl: String) -> Unit,
    onUpdateNasUrls: (lanUrl: String, tailscaleUrl: String) -> Unit,
    onDisconnectNas: () -> Unit,
    onNasAutoSyncToggle: (Boolean) -> Unit,
    onGoogleCalendarToggle: (Boolean) -> Unit,
    onCalendarPermissionResult: (Boolean) -> Unit,
    onSyncShiftsToGoogleToggle: (Boolean) -> Unit,
    onSelectTargetGoogleCalendar: (Long) -> Unit,
    onToggleVisibleGoogleCalendar: (Long) -> Unit,
    onSyncGoogleCalendarNow: () -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorToggle: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var lanUrlInput by remember(preferences.nasServerUrl) { mutableStateOf(preferences.nasServerUrl) }
    var tailscaleUrlInput by remember(preferences.nasTailscaleUrl) { mutableStateOf(preferences.nasTailscaleUrl) }
    var passphraseInput by remember { mutableStateOf("") }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val granted = result[Manifest.permission.READ_CALENDAR] == true
        onCalendarPermissionResult(granted)
    }

    val openWebUi: () -> Unit = {
        onUpdateNasUrls(lanUrlInput, tailscaleUrlInput)
        val rawUrl = when {
            preferences.nasLastRoute.equals("Tailscale", ignoreCase = true) && tailscaleUrlInput.isNotBlank() ->
                tailscaleUrlInput.trim()
            lanUrlInput.isNotBlank() -> lanUrlInput.trim()
            tailscaleUrlInput.isNotBlank() -> tailscaleUrlInput.trim()
            else -> preferences.activeWebUiUrl
        }
        if (rawUrl.isNotBlank()) {
            val normalized = if (rawUrl.startsWith("http://", ignoreCase = true) ||
                rawUrl.startsWith("https://", ignoreCase = true)
            ) {
                rawUrl
            } else {
                "http://$rawUrl"
            }
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)))
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("NAS & Settings") },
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
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Self-Hosted CalendarS NAS Sync Card (LAN + Tailscale)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val activeRoute = nasSyncStatus.activeRoute.ifBlank { preferences.nasLastRoute }
                    val routeSuffix = if (activeRoute.isNotBlank()) " ($activeRoute)" else ""
                    val serverLabel = preferences.nasServerName.ifBlank { "CalendarS NAS" }

                    val (statusIcon, statusTint, statusSubtitle) = when (nasSyncStatus.state) {
                        NasConnectionState.SYNCED -> Triple(
                            Icons.Default.CloudDone,
                            Color(0xFF16A34A),
                            "Connected to $serverLabel$routeSuffix",
                        )
                        NasConnectionState.SYNCING -> Triple(
                            Icons.Default.CloudSync,
                            MaterialTheme.colorScheme.primary,
                            "Syncing with $serverLabel…",
                        )
                        NasConnectionState.OFFLINE -> Triple(
                            Icons.Default.CloudOff,
                            MaterialTheme.colorScheme.onSurfaceVariant,
                            if (nasSyncStatus.pendingChanges > 0) {
                                "Offline · ${nasSyncStatus.pendingChanges} pending"
                            } else if (preferences.isNasConfigured) {
                                "Connected to $serverLabel$routeSuffix · offline"
                            } else {
                                "Offline only · not connected"
                            },
                        )
                        NasConnectionState.AUTH_ERROR -> Triple(
                            Icons.Default.ErrorOutline,
                            MaterialTheme.colorScheme.error,
                            nasSyncStatus.message.ifBlank { "Auth error — sign in again" },
                        )
                        NasConnectionState.NOT_CONFIGURED -> Triple(
                            Icons.Default.CloudOff,
                            MaterialTheme.colorScheme.onSurfaceVariant,
                            "Offline only · enter LAN or Tailscale URL",
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (nasSyncStatus.state == NasConnectionState.SYNCING) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.4.dp,
                            )
                        } else {
                            Icon(
                                imageVector = statusIcon,
                                contentDescription = null,
                                tint = statusTint,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Self-Hosted CalendarS NAS Sync",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = statusSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    OutlinedTextField(
                        value = lanUrlInput,
                        onValueChange = { lanUrlInput = it },
                        label = { Text("LAN Server URL") },
                        placeholder = { Text("http://192.168.4.22:8787") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = tailscaleUrlInput,
                        onValueChange = { tailscaleUrlInput = it },
                        label = { Text("Tailscale Server URL") },
                        placeholder = { Text("http://ugreenology:8787") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (preferences.isNasConfigured && nasSyncStatus.state != NasConnectionState.AUTH_ERROR) {
                        val lastSyncedStr = if (preferences.nasLastSyncAt > 0L) {
                            val fmt = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.getDefault())
                            "Last synced: " + Instant.ofEpochMilli(preferences.nasLastSyncAt)
                                .atZone(ZoneId.systemDefault())
                                .format(fmt)
                        } else {
                            "Not synced yet"
                        }
                        Text(
                            text = lastSyncedStr,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Automatic Background Sync",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    "Syncs edits automatically & every 15 min",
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

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { onSyncNasNow(lanUrlInput, tailscaleUrlInput) },
                                enabled = nasSyncStatus.state != NasConnectionState.SYNCING &&
                                    (lanUrlInput.isNotBlank() || tailscaleUrlInput.isNotBlank()),
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp),
                            ) {
                                Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sync Now", fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = onDisconnectNas,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp),
                            ) {
                                Text("Sign Out", fontWeight = FontWeight.Medium)
                            }
                        }

                        OutlinedButton(
                            onClick = openWebUi,
                            enabled = lanUrlInput.isNotBlank() || tailscaleUrlInput.isNotBlank(),
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                        ) {
                            Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Open CalendarS Web UI in Browser")
                        }
                    } else {
                        OutlinedTextField(
                            value = passphraseInput,
                            onValueChange = { passphraseInput = it },
                            label = { Text("Passphrase") },
                            placeholder = { Text("CALENDARS_PASSPHRASE from Docker") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = {
                                    onPairWithNas(lanUrlInput, tailscaleUrlInput, passphraseInput)
                                    passphraseInput = ""
                                },
                                enabled = (lanUrlInput.isNotBlank() || tailscaleUrlInput.isNotBlank()) &&
                                    passphraseInput.isNotBlank() &&
                                    nasSyncStatus.state != NasConnectionState.SYNCING,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp),
                            ) {
                                Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Connect & Sync", fontWeight = FontWeight.SemiBold)
                            }
                            if (preferences.isNasConfigured) {
                                OutlinedButton(
                                    onClick = onDisconnectNas,
                                    shape = CircleShape,
                                    modifier = Modifier.height(46.dp),
                                ) {
                                    Text("Sign Out")
                                }
                            }
                        }

                        if (lanUrlInput.isNotBlank() || tailscaleUrlInput.isNotBlank()) {
                            OutlinedButton(
                                onClick = openWebUi,
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp),
                            ) {
                                Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Open CalendarS Web UI in Browser")
                            }
                        }
                    }
                }
            }

            // 2. Google Calendar Sync (Optional, uses default Google account on device)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val googleCalendars = remember(deviceCalendars) {
                        val googleOnly = deviceCalendars.filter { it.accountType.equals("com.google", ignoreCase = true) }
                        googleOnly.ifEmpty { deviceCalendars }
                    }
                    val defaultGoogleCal = remember(googleCalendars, preferences.targetSyncCalendarId) {
                        preferences.targetSyncCalendarId?.let { id -> googleCalendars.firstOrNull { it.id == id } }
                            ?: googleCalendars.firstOrNull { it.isPrimary && it.canWrite }
                            ?: googleCalendars.firstOrNull { it.canWrite }
                            ?: googleCalendars.firstOrNull()
                    }
                    val isGoogleActive = preferences.googleCalendarSyncEnabled && hasCalendarPermission

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = if (isGoogleActive) Icons.Default.CheckCircle else Icons.Default.CalendarMonth,
                            contentDescription = null,
                            tint = if (isGoogleActive) Color(0xFF16A34A) else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Google Calendar Sync",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = when {
                                    isGoogleActive && defaultGoogleCal != null ->
                                        "Using device account: ${defaultGoogleCal.accountName.ifBlank { defaultGoogleCal.displayName }}"
                                    isGoogleActive ->
                                        "Enabled · no Google calendar found on device"
                                    else ->
                                        "Optional · uses your device's default Google account"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = isGoogleActive,
                            onCheckedChange = { wantEnabled ->
                                if (wantEnabled && !hasCalendarPermission) {
                                    calendarPermissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.READ_CALENDAR,
                                            Manifest.permission.WRITE_CALENDAR,
                                        ),
                                    )
                                } else {
                                    onGoogleCalendarToggle(wantEnabled)
                                }
                            },
                        )
                    }

                    if (isGoogleActive) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Mirror Shifts to Google Calendar",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    "Automatically writes assigned shifts to ${defaultGoogleCal?.displayName ?: "default Google calendar"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = preferences.syncShiftsToGoogleCalendar,
                                onCheckedChange = onSyncShiftsToGoogleToggle,
                            )
                        }

                        if (googleCalendars.size > 1) {
                            Text(
                                text = "Visible Google Calendars",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val activeVisibleIds = preferences.visibleCalendarIds ?: run {
                                val acct = defaultGoogleCal?.accountName.orEmpty()
                                if (acct.isNotBlank()) {
                                    googleCalendars.filter { it.accountName.equals(acct, ignoreCase = true) }.map { it.id }.toSet()
                                } else {
                                    googleCalendars.map { it.id }.toSet()
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                googleCalendars.forEach { cal ->
                                    val selected = cal.id in activeVisibleIds
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onToggleVisibleGoogleCalendar(cal.id) },
                                        leadingIcon = {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(ShiftPalette.colorFromArgb(cal.colorArgb)),
                                            )
                                        },
                                        label = { Text(cal.displayName, maxLines = 1) },
                                    )
                                }
                            }
                        }

                        val writableGoogleCals = googleCalendars.filter { it.canWrite }
                        if (writableGoogleCals.size > 1 && preferences.syncShiftsToGoogleCalendar) {
                            Text(
                                text = "Shift Destination Calendar",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                writableGoogleCals.forEach { cal ->
                                    FilterChip(
                                        selected = defaultGoogleCal?.id == cal.id,
                                        onClick = { onSelectTargetGoogleCalendar(cal.id) },
                                        label = { Text(cal.displayName, maxLines = 1) },
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = onSyncGoogleCalendarNow,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp),
                        ) {
                            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Sync Google Calendar Now")
                        }
                    }
                }
            }

            // 3. Appearance Card (matching Kept layout)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = "Appearance",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = preferences.themeMode == mode,
                                onClick = { onThemeModeChange(mode) },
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
                                "Match app chrome to your Android wallpaper palette",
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

            HorizontalDivider()

            // 4. Shift Presets
            SectionHeader(title = "Shift Presets", actionLabel = "Add", onAction = onAddPreset)
            if (presets.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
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
                            shape = RoundedCornerShape(14.dp),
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

            // 5. Recurring Events
            SectionHeader(title = "Recurring Events", actionLabel = "Add", onAction = onAddRecurringEvent)
            if (recurringEvents.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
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
                            shape = RoundedCornerShape(14.dp),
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

            // 6. Secondary Tags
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
