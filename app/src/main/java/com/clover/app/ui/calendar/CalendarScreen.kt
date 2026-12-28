package com.clover.app.ui.calendar

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.clover.app.data.calendar.DeviceCalendarImporter
import com.clover.app.data.calendar.DeviceCalendarInfo
import com.clover.app.data.local.CloverSettings
import com.clover.app.domain.CalendarEngine
import com.clover.app.domain.CalendarEvent
import com.clover.app.domain.OwnerTag
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun CalendarScreen(
    settings: CloverSettings,
    events: List<CalendarEvent>,
    onSaveEvent: (title: String, date: String, time: String?, notes: String, owner: OwnerTag, reminderMin: Int?, existingId: String?) -> Unit,
    onDeleteEvent: (CalendarEvent) -> Unit,
    onImportIcs: (String) -> Unit,
    onImportDeviceCalendar: (List<CalendarEvent>) -> Unit,
    onExportIcs: suspend () -> String,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentMonth by remember { mutableStateOf(YearMonth.now()) }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<CalendarEvent?>(null) }
    var deviceCalendars by remember { mutableStateOf<List<DeviceCalendarInfo>?>(null) }
    var isImportingDeviceCal by remember { mutableStateOf(false) }

    fun openGoogleCalendarPicker() {
        scope.launch {
            val cals = DeviceCalendarImporter.listCalendars(context)
            if (cals.isEmpty()) {
                onShowMessage("No synced Google or device calendars found on this phone")
            } else {
                deviceCalendars = cals
            }
        }
    }

    val calendarPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            openGoogleCalendarPicker()
        } else {
            onShowMessage("Allow Calendar permission to import from Google Calendar")
        }
    }

    val grid = remember(currentMonth) { CalendarEngine.buildMonthGrid(currentMonth) }
    val monthEvents = remember(events, currentMonth) { CalendarEngine.eventsByDateForMonth(events, currentMonth) }
    val dayEvents = remember(events, selectedDate) { CalendarEngine.eventsForDate(events, selectedDate) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val content = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (!content.isNullOrBlank()) {
                onImportIcs(content)
            } else {
                onShowMessage("Could not read .ics file")
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri ->
        if (uri != null) {
            scope.launch {
                val ics = onExportIcs()
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(ics) }
                }.onSuccess {
                    onShowMessage("Exported Clover calendar (.ics) for Google Calendar!")
                }.onFailure {
                    onShowMessage("Failed to save .ics file")
                }
            }
        }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add Event")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Month Header + Google Calendar .ics Import/Export
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { currentMonth = currentMonth.minusMonths(1) }) {
                            Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous month")
                        }
                        Text(
                            text = currentMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                            style = MaterialTheme.typography.titleLarge
                        )
                        IconButton(onClick = { currentMonth = currentMonth.plusMonths(1) }) {
                            Icon(Icons.Rounded.ChevronRight, contentDescription = "Next month")
                        }
                    }
                    TextButton(onClick = {
                        currentMonth = YearMonth.now()
                        selectedDate = LocalDate.now()
                    }) {
                        Text("Today")
                    }
                }
            }

            // Google Calendar direct import + .ics toolbar
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.READ_CALENDAR
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                openGoogleCalendarPicker()
                            } else {
                                calendarPermLauncher.launch(Manifest.permission.READ_CALENDAR)
                            }
                        },
                        enabled = !isImportingDeviceCal,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.EventAvailable, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (isImportingDeviceCal) "Importing Google Calendar..." else "Import from Google Calendar")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("text/calendar", "*/*")) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import .ics")
                        }
                        OutlinedButton(
                            onClick = { exportLauncher.launch("clover-calendar.ics") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export .ics")
                        }
                    }
                }
            }

            // Calendar Month Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            listOf("S", "M", "T", "W", "T", "F", "S").forEach { dayName ->
                                Text(
                                    text = dayName,
                                    modifier = Modifier.weight(1f),
                                    textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))

                        grid.chunked(7).forEach { week ->
                            Row(modifier = Modifier.fillMaxWidth()) {
                                week.forEach { date ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .padding(2.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    date == selectedDate -> MaterialTheme.colorScheme.primary
                                                    date == LocalDate.now() -> MaterialTheme.colorScheme.primaryContainer
                                                    else -> androidx.compose.ui.graphics.Color.Transparent
                                                }
                                            )
                                            .clickable(enabled = date != null) { if (date != null) selectedDate = date },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (date != null) {
                                            val dots = monthEvents[date].orEmpty()
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    text = date.dayOfMonth.toString(),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = if (date == selectedDate || date == LocalDate.now()) FontWeight.Bold else FontWeight.Normal,
                                                    color = when {
                                                        date == selectedDate -> MaterialTheme.colorScheme.onPrimary
                                                        else -> MaterialTheme.colorScheme.onSurface
                                                    }
                                                )
                                                if (dots.isNotEmpty()) {
                                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                                        dots.take(3).forEach { evt ->
                                                            val dotColor = when (evt.ownerTag) {
                                                                OwnerTag.PARTNER_A -> MaterialTheme.colorScheme.primary
                                                                OwnerTag.PARTNER_B -> MaterialTheme.colorScheme.secondary
                                                                OwnerTag.BOTH -> MaterialTheme.colorScheme.tertiary
                                                            }
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(5.dp)
                                                                    .clip(CircleShape)
                                                                    .background(
                                                                        if (date == selectedDate) MaterialTheme.colorScheme.onPrimary else dotColor
                                                                    )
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
                    }
                }
            }

            // Selected Day Agenda
            item {
                Text(
                    text = selectedDate.format(DateTimeFormatter.ofPattern("EEEE, MMM d")),
                    style = MaterialTheme.typography.titleLarge
                )
            }

            if (dayEvents.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    ) {
                        Text(
                            text = "No plans yet — tap + to add an event or reminder.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(dayEvents, key = { it.id }) { evt ->
                    val ownerLabel = when (evt.ownerTag) {
                        OwnerTag.PARTNER_A -> settings.partnerAName
                        OwnerTag.PARTNER_B -> settings.partnerBName
                        OwnerTag.BOTH -> "Both"
                    }
                    val ownerColor = when (evt.ownerTag) {
                        OwnerTag.PARTNER_A -> MaterialTheme.colorScheme.primary
                        OwnerTag.PARTNER_B -> MaterialTheme.colorScheme.secondary
                        OwnerTag.BOTH -> MaterialTheme.colorScheme.tertiary
                    }

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingEvent = evt },
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(5.dp)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(ownerColor)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(evt.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = listOfNotNull(
                                        evt.eventTime ?: "All day",
                                        ownerLabel,
                                        evt.reminderMinutesBefore?.let { formatReminderLabel(it) }
                                    ).joinToString(" • "),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (evt.notes.isNotBlank()) {
                                    Text(
                                        evt.notes,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            IconButton(onClick = {
                                openInGoogleCalendar(context, evt)
                            }) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Send to Google Calendar")
                            }
                            IconButton(onClick = { onDeleteEvent(evt) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete event")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog || editingEvent != null) {
        val currentEdit = editingEvent
        AddEventDialog(
            defaultDate = selectedDate,
            existingEvent = currentEdit,
            settings = settings,
            onSave = { title, date, time, notes, owner, reminder ->
                onSaveEvent(title, date, time, notes, owner, reminder, currentEdit?.id)
                showAddDialog = false
                editingEvent = null
            },
            onDismiss = {
                showAddDialog = false
                editingEvent = null
            }
        )
    }

    deviceCalendars?.let { cals ->
        GoogleCalendarImportDialog(
            calendars = cals,
            settings = settings,
            onImport = { selectedIds, ownerTag ->
                deviceCalendars = null
                isImportingDeviceCal = true
                scope.launch {
                    val imported = DeviceCalendarImporter.readEventsFromCalendars(
                        context = context,
                        calendarIds = selectedIds,
                        coupleCode = settings.coupleCode,
                        ownerTag = ownerTag
                    )
                    isImportingDeviceCal = false
                    onImportDeviceCalendar(imported)
                }
            },
            onDismiss = { deviceCalendars = null }
        )
    }
}

@Composable
private fun GoogleCalendarImportDialog(
    calendars: List<DeviceCalendarInfo>,
    settings: CloverSettings,
    onImport: (Set<Long>, OwnerTag) -> Unit,
    onDismiss: () -> Unit
) {
    val defaultSelected = remember(calendars) {
        val preferred = calendars.firstOrNull { it.isGoogleAccount && it.isPrimary }
            ?: calendars.firstOrNull { it.isGoogleAccount }
            ?: calendars.firstOrNull()
        setOfNotNull(preferred?.id)
    }
    var selectedIds by remember(calendars) { mutableStateOf(defaultSelected) }
    var ownerTag by remember { mutableStateOf(OwnerTag.BOTH) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import from Google Calendar") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Pick the calendar(s) to copy into Clover (past 30 days through 1 year ahead). Imported events automatically sync to both phones.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    calendars.forEach { cal ->
                        val checked = cal.id in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    selectedIds = if (checked) selectedIds - cal.id else selectedIds + cal.id
                                }
                                .padding(vertical = 4.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    selectedIds = if (isChecked) selectedIds + cal.id else selectedIds - cal.id
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(cal.displayName, style = MaterialTheme.typography.bodyMedium)
                                if (cal.accountName.isNotBlank() && cal.accountName != cal.displayName) {
                                    Text(
                                        cal.accountName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                Text("Tag imported events for:", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = ownerTag == OwnerTag.BOTH,
                        onClick = { ownerTag = OwnerTag.BOTH },
                        label = { Text("Both") }
                    )
                    FilterChip(
                        selected = ownerTag == OwnerTag.PARTNER_A,
                        onClick = { ownerTag = OwnerTag.PARTNER_A },
                        label = { Text(settings.partnerAName) }
                    )
                    FilterChip(
                        selected = ownerTag == OwnerTag.PARTNER_B,
                        onClick = { ownerTag = OwnerTag.PARTNER_B },
                        label = { Text(settings.partnerBName) }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onImport(selectedIds, ownerTag) },
                enabled = selectedIds.isNotEmpty()
            ) {
                Text("Import & Sync")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AddEventDialog(
    defaultDate: LocalDate,
    existingEvent: CalendarEvent? = null,
    settings: CloverSettings,
    onSave: (String, String, String?, String, OwnerTag, Int?) -> Unit,
    onDismiss: () -> Unit
) {
    val presetOptions = setOf(null, 15, 60, 1440)
    var title by remember(existingEvent?.id) { mutableStateOf(existingEvent?.title ?: "") }
    var dateText by remember(existingEvent?.id) { mutableStateOf(existingEvent?.eventDate ?: defaultDate.toString()) }
    var timeText by remember(existingEvent?.id) {
        mutableStateOf(if (existingEvent == null) "18:30" else existingEvent.eventTime.orEmpty())
    }
    var notes by remember(existingEvent?.id) { mutableStateOf(existingEvent?.notes ?: "") }
    var owner by remember(existingEvent?.id) { mutableStateOf(existingEvent?.ownerTag ?: OwnerTag.BOTH) }
    var reminderPreset by remember(existingEvent?.id) {
        mutableStateOf(
            if (existingEvent == null) 60
            else if (existingEvent.reminderMinutesBefore in presetOptions) existingEvent.reminderMinutesBefore
            else null
        )
    }
    var customMinutesText by remember(existingEvent?.id) {
        mutableStateOf(
            if (existingEvent != null && existingEvent.reminderMinutesBefore !in presetOptions) {
                existingEvent.reminderMinutesBefore?.toString().orEmpty()
            } else ""
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existingEvent == null) "New Shared Event" else "Edit Shared Event") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dateText,
                        onValueChange = { dateText = it },
                        label = { Text("Date") },
                        singleLine = true,
                        modifier = Modifier.weight(1.3f)
                    )
                    OutlinedTextField(
                        value = timeText,
                        onValueChange = { timeText = it },
                        label = { Text("Time (HH:mm)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (optional)") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Who's it for?", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = owner == OwnerTag.BOTH,
                        onClick = { owner = OwnerTag.BOTH },
                        label = { Text("Both") }
                    )
                    FilterChip(
                        selected = owner == OwnerTag.PARTNER_A,
                        onClick = { owner = OwnerTag.PARTNER_A },
                        label = { Text(settings.partnerAName) }
                    )
                    FilterChip(
                        selected = owner == OwnerTag.PARTNER_B,
                        onClick = { owner = OwnerTag.PARTNER_B },
                        label = { Text(settings.partnerBName) }
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reminder Notification", style = MaterialTheme.typography.labelMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(null to "Off", 15 to "15m", 60 to "1h", 1440 to "1d").forEach { (mins, label) ->
                        FilterChip(
                            selected = reminderPreset == mins && customMinutesText.isBlank(),
                            onClick = {
                                reminderPreset = mins
                                customMinutesText = ""
                            },
                            label = { Text(label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = customMinutesText,
                    onValueChange = { customMinutesText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Or custom minutes before (e.g. 45)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val validDate = runCatching { LocalDate.parse(dateText.trim()) }.isSuccess
                if (title.isNotBlank() && validDate) {
                    val reminder = customMinutesText.toIntOrNull() ?: reminderPreset
                    onSave(title, dateText.trim(), timeText.trim().ifBlank { null }, notes, owner, reminder)
                }
            }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun formatReminderLabel(minutes: Int): String = when {
    minutes == 0 -> "Remind at start"
    minutes < 60 -> "Remind ${minutes}m before"
    minutes % 1440 == 0 -> "Remind ${minutes / 1440}d before"
    minutes % 60 == 0 -> "Remind ${minutes / 60}h before"
    else -> "Remind ${minutes}m before"
}

private fun openInGoogleCalendar(context: android.content.Context, event: CalendarEvent) {
    val date = runCatching { LocalDate.parse(event.eventDate) }.getOrElse { LocalDate.now() }
    val time = event.eventTime?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
    val intent = Intent(Intent.ACTION_INSERT).apply {
        data = CalendarContract.Events.CONTENT_URI
        putExtra(CalendarContract.Events.TITLE, event.title)
        putExtra(CalendarContract.Events.DESCRIPTION, event.notes)
        if (time != null) {
            val startMillis = LocalDateTime.of(date, time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startMillis + 3_600_000L)
        } else {
            val startMillis = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
        }
    }
    runCatching { context.startActivity(intent) }
}
