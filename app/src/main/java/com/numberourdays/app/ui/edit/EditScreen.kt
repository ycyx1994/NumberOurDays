package com.numberourdays.app.ui.edit

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.numberourdays.app.App
import com.numberourdays.app.R
import com.numberourdays.app.data.DayEvent
import com.numberourdays.app.data.EventKind
import com.numberourdays.app.data.RepeatUnit
import com.numberourdays.app.domain.DateCalculator
import com.numberourdays.app.notify.NotificationHelper
import com.numberourdays.app.ui.components.NodTopBar
import com.numberourdays.app.ui.components.rememberCurrentDate
import com.numberourdays.app.ui.theme.NodButtonShape
import com.numberourdays.app.ui.theme.NodFieldShape
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import com.numberourdays.app.ui.theme.LocalNodBrand

@Composable
private fun ProvideChineseDateLocale(content: @Composable () -> Unit) {
    val configuration = LocalConfiguration.current
    val zhConfig = remember(configuration) {
        android.content.res.Configuration(configuration).apply {
            setLocale(Locale.CHINA)
        }
    }
    CompositionLocalProvider(LocalConfiguration provides zhConfig) {
        content()
    }
}

private fun formatIsoDate(cal: Calendar): String =
    String.format(
        Locale.CHINA,
        "%04d-%02d-%02d",
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.DAY_OF_MONTH),
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(
    eventId: String?,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    val repo = App.repository
    val events by repo.events.collectAsState()
    val initialLoaded by repo.initialLoaded.collectAsState()
    val context = LocalContext.current
    val existing = eventId?.let { id -> events.find { it.id == id } }

    // Gate before declaring form rememberSaveable state: initializing before Room's first snapshot
    // would lock blank/default fields and later overwrite the real event on save.
    if (eventId != null && !initialLoaded) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = { NodTopBar(title = stringResource(R.string.edit), onBack = onBack) },
        ) { padding ->
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        }
        return
    }
    if (eventId != null && existing == null) {
        // Unknown or deleted id is NOT an "add" form — never let save fall back to creating/overwriting.
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = { NodTopBar(title = stringResource(R.string.detail), onBack = onBack) },
        ) { padding ->
            Text(
                text = stringResource(R.string.event_missing),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            )
        }
        return
    }

    val today = rememberCurrentDate()

    var title by rememberSaveable { mutableStateOf(existing?.title.orEmpty()) }
    var dateText by rememberSaveable { mutableStateOf(existing?.date ?: DateCalculator.format(today)) }
    var note by rememberSaveable { mutableStateOf(existing?.note.orEmpty()) }
    var repeatOn by rememberSaveable {
        mutableStateOf(existing?.repeatUnit?.let { it != RepeatUnit.NONE } ?: false)
    }
    var repeatUnitName by rememberSaveable {
        mutableStateOf(
            existing?.repeatUnit?.takeIf { it != RepeatUnit.NONE }?.name ?: RepeatUnit.YEAR.name
        )
    }
    var repeatInterval by rememberSaveable { mutableStateOf((existing?.repeatInterval ?: 1).coerceIn(1, 999)) }
    var remindOn by rememberSaveable { mutableStateOf(existing?.remindEnabled ?: false) }
    var remindHour by rememberSaveable { mutableStateOf((existing?.remindHour ?: 8).toString()) }
    var remindMinute by rememberSaveable { mutableStateOf((existing?.remindMinute ?: 0).toString()) }
    var showExactAlarmDialog by rememberSaveable { mutableStateOf(false) }
    var errorText by rememberSaveable { mutableStateOf<String?>(null) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showTimePicker by rememberSaveable { mutableStateOf(false) }

    val repeatUnit = if (repeatOn) RepeatUnit.valueOf(repeatUnitName) else RepeatUnit.NONE
    val preview = if (title.isNotBlank() && DateCalculator.isValidDate(dateText)) {
        val draft = DayEvent(
            id = "preview",
            title = title,
            date = dateText,
            repeatUnit = repeatUnit,
            repeatInterval = repeatInterval,
        )
        DateCalculator.computeDisplay(draft, today)
    } else null

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            NodTopBar(
                title = stringResource(if (existing != null) R.string.edit else R.string.add),
                onBack = onBack,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(stringResource(R.string.title_label), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = title,
                onValueChange = { if (it.length <= 30) title = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.title_hint), color = MaterialTheme.colorScheme.outline) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                shape = NodFieldShape,
                colors = nodFieldColors(),
            )

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.date_label), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            // ISO date field with calendar affordance
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(NodFieldShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(1.dp, MaterialTheme.colorScheme.outline, NodFieldShape)
                    .clickable { showDatePicker = true }
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = dateText,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.Outlined.CalendarMonth,
                    contentDescription = stringResource(R.string.choose_date),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }

            if (preview != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (preview.kind == EventKind.REPEAT) {
                        "距离「$title」${preview.label}"
                    } else preview.label,
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 13.sp,
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.repeat_label),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = repeatOn,
                    onCheckedChange = { repeatOn = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        uncheckedTrackColor = MaterialTheme.colorScheme.outline,
                    ),
                )
            }

            if (repeatOn) {
                Spacer(Modifier.height(10.dp))
                // Interval: label on its own row, stepper wide and easy to tap
                Text(
                    text = stringResource(R.string.repeat_every),
                    color = LocalNodBrand.current.n700,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StepButton(label = "−", onClick = { repeatInterval = (repeatInterval - 1).coerceAtLeast(1) })
                    Text(
                        text = repeatInterval.toString(),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .widthIn(min = 40.dp)
                            .padding(horizontal = 8.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    StepButton(label = "+", onClick = { repeatInterval = (repeatInterval + 1).coerceAtMost(999) })
                    Text(
                        text = stringResource(R.string.repeat_interval_unit),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                    )
                }
                Spacer(Modifier.height(12.dp))
                // Unit chips on their own row so they are not crushed
                Text(
                    text = stringResource(R.string.repeat_unit_label),
                    color = LocalNodBrand.current.n700,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        RepeatUnit.DAY to stringResource(R.string.unit_day),
                        RepeatUnit.WEEK to "周",
                        RepeatUnit.MONTH to stringResource(R.string.unit_month),
                        RepeatUnit.YEAR to stringResource(R.string.unit_year),
                    ).forEach { (unit, label) ->
                        FilterChip(
                            selected = repeatUnitName == unit.name,
                            onClick = { repeatUnitName = unit.name },
                            label = {
                                Text(
                                    label,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                containerColor = MaterialTheme.colorScheme.background,
                                labelColor = LocalNodBrand.current.n700,
                            ),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }

            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.remind_label),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = remindOn,
                    onCheckedChange = { remindOn = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        uncheckedTrackColor = MaterialTheme.colorScheme.outline,
                    ),
                )
            }
            Text(stringResource(R.string.remind_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            if (remindOn) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.remind_time_label), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                val currentHour = remindHour.toIntOrNull()?.coerceIn(0, 23) ?: 8
                val currentMinute = remindMinute.toIntOrNull()?.coerceIn(0, 59) ?: 0
                val presets = listOf(
                    Triple(8, 0, stringResource(R.string.remind_time_8)),
                    Triple(12, 0, stringResource(R.string.remind_time_12)),
                    Triple(20, 0, stringResource(R.string.remind_time_20)),
                )
                val matchedPreset = presets.any { (h, m, _) -> h == currentHour && m == currentMinute }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { (h, m, label) ->
                        FilterChip(
                            selected = h == currentHour && m == currentMinute,
                            onClick = {
                                remindHour = h.toString()
                                remindMinute = m.toString()
                            },
                            label = { Text(label, fontSize = 13.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                containerColor = MaterialTheme.colorScheme.background,
                                labelColor = LocalNodBrand.current.n700,
                            ),
                        )
                    }
                    FilterChip(
                        selected = !matchedPreset,
                        onClick = { showTimePicker = true },
                        label = {
                            Text(
                                text = if (matchedPreset) {
                                    stringResource(R.string.remind_time_custom)
                                } else {
                                    stringResource(
                                        R.string.remind_time_custom_fmt,
                                        currentHour,
                                        currentMinute,
                                    )
                                },
                                fontSize = 13.sp,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            containerColor = MaterialTheme.colorScheme.background,
                            labelColor = LocalNodBrand.current.n700,
                        ),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.note_label), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = note,
                onValueChange = { if (it.length <= 100) note = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(100.dp),
                placeholder = { Text(stringResource(R.string.note_hint), color = MaterialTheme.colorScheme.outline) },
                shape = NodFieldShape,
                colors = nodFieldColors(),
            )

            errorText?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }

            Spacer(Modifier.height(20.dp))
            Button(
                onClick = {
                    val err = DateCalculator.validateForm(title, dateText, repeatUnit, repeatInterval)
                    if (err != null) {
                        errorText = err
                        return@Button
                    }
                    errorText = null
                    val now = System.currentTimeMillis()
                    val payload = DayEvent(
                        id = existing?.id ?: repo.createId(),
                        title = title.trim(),
                        date = dateText,
                        note = note.trim().ifEmpty { null },
                        starred = existing?.starred ?: false,
                        starRank = existing?.starRank,
                        repeatUnit = repeatUnit,
                        repeatInterval = if (repeatOn) repeatInterval else 1,
                        remindEnabled = remindOn,
                        remindHour = remindHour.toIntOrNull()?.coerceIn(0, 23) ?: 8,
                        remindMinute = remindMinute.toIntOrNull()?.coerceIn(0, 59) ?: 0,
                        createdAt = existing?.createdAt ?: now,
                        updatedAt = now,
                    )
                    repo.upsert(payload)
                    if (remindOn && !NotificationHelper.canPost(context)) {
                        Toast.makeText(
                            context,
                            R.string.notif_permission_needed,
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    if (remindOn && !com.numberourdays.app.notify.ReminderScheduler.canScheduleExact(context)) {
                        showExactAlarmDialog = true
                    } else {
                        onSaved()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.background),
                shape = NodButtonShape,
            ) {
                Text(stringResource(R.string.save), fontSize = 14.sp)
            }

            Spacer(Modifier.height(40.dp))
        }
    }

    if (showExactAlarmDialog) {
        AlertDialog(
            onDismissRequest = {
                showExactAlarmDialog = false
                onSaved()
            },
            title = { Text(stringResource(R.string.exact_alarm_title)) },
            text = { Text(stringResource(R.string.exact_alarm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExactAlarmDialog = false
                        val intent = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                            android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                .setData(android.net.Uri.parse("package:${context.packageName}"))
                        } else {
                            android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                .setData(android.net.Uri.fromParts("package", context.packageName, null))
                        }
                        val appDetailsIntent = android.content.Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.fromParts("package", context.packageName, null),
                        )
                        val target = if (intent.resolveActivity(context.packageManager) != null) intent else appDetailsIntent
                        runCatching { context.startActivity(target) }
                            .onFailure { runCatching { context.startActivity(appDetailsIntent) } }
                        onSaved()
                    },
                ) { Text(stringResource(R.string.exact_alarm_go)) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showExactAlarmDialog = false
                        onSaved()
                    },
                ) { Text(stringResource(R.string.exact_alarm_skip)) }
            },
        )
    }

    if (showDatePicker) {
        val parsed = DateCalculator.parse(dateText) ?: today
        val utc = TimeZone.getTimeZone("UTC")
        val initialMillis = remember(parsed) {
            Calendar.getInstance(utc).apply {
                clear()
                set(parsed.year, parsed.monthNumber - 1, parsed.dayOfMonth)
            }.timeInMillis
        }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialMillis,
            yearRange = 1900..2100,
        )
        val selectedIso = datePickerState.selectedDateMillis?.let { millis ->
            formatIsoDate(Calendar.getInstance(utc).apply { timeInMillis = millis })
        } ?: dateText

        ProvideChineseDateLocale {
            // No chrome title — DatePicker alone is enough
            DatePickerDialog(
                onDismissRequest = { showDatePicker = false },
                confirmButton = {
                    TextButton(onClick = {
                        dateText = selectedIso
                        showDatePicker = false
                    }) { Text("确定", color = MaterialTheme.colorScheme.primary) }
                },
                dismissButton = {
                    TextButton(onClick = { showDatePicker = false }) { Text("取消") }
                },
            ) {
                DatePicker(
                    state = datePickerState,
                    showModeToggle = false,
                )
            }
        }
    }

    if (showTimePicker) {
        val initHour = remindHour.toIntOrNull()?.coerceIn(0, 23) ?: 8
        val initMinute = remindMinute.toIntOrNull()?.coerceIn(0, 59) ?: 0
        val timeState = rememberTimePickerState(initialHour = initHour, initialMinute = initMinute)
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text(stringResource(R.string.remind_time_custom)) },
            text = {
                TimePicker(state = timeState)
            },
            confirmButton = {
                TextButton(onClick = {
                    remindHour = timeState.hour.toString()
                    remindMinute = timeState.minute.toString()
                    showTimePicker = false
                }) { Text("确定", color = MaterialTheme.colorScheme.primary) }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        color = LocalNodBrand.current.n700,
        fontSize = 16.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .size(28.dp)
            .clip(NodButtonShape)
            .border(1.dp, MaterialTheme.colorScheme.outline, NodButtonShape)
            .clickable(onClick = onClick)
            .padding(top = 3.dp),
    )
}

@Composable
private fun nodFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.background,
    unfocusedContainerColor = MaterialTheme.colorScheme.background,
    disabledContainerColor = MaterialTheme.colorScheme.background,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    cursorColor = MaterialTheme.colorScheme.primary,
)
