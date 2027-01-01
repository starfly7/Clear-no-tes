package io.github.starfly7.clearnotes.ui

import android.text.format.DateFormat as AndroidDateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.starfly7.clearnotes.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Two-step picker for the "notes changed since" filter: first a date, then a time.
 *
 * Accessibility notes:
 *  - The date step uses Material's DatePicker, which has a built-in keyboard entry mode.
 *  - The time step opens in keyboard entry (plain text fields), which works well with TalkBack,
 *    Switch Access and Voice Access. A button switches to the clock dial for people who prefer it.
 *  - Every step has a visible Back/Cancel button, and the chosen date is repeated as text on the time step.
 *
 * [initialMillis] is the filter that is currently active, or null for none.
 * [onApply] receives the chosen moment in epoch milliseconds.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeFilterFlow(
    initialMillis: Long?,
    onApply: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }

    // Start from the active filter if there is one; otherwise today at 12:00 AM.
    val initial = remember(initialMillis) {
        initialMillis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() }
            ?: LocalDate.now(zone).atStartOfDay()
    }

    var showTimeStep by rememberSaveable { mutableStateOf(false) }
    var useKeyboardTimeEntry by rememberSaveable { mutableStateOf(true) }

    // The date picker works in UTC midnight milliseconds.
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initial.toLocalDate()
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    )
    val timePickerState = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = AndroidDateFormat.is24HourFormat(context)
    )

    val selectedDate: LocalDate? = datePickerState.selectedDateMillis?.let {
        Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
    }

    if (!showTimeStep) {
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(
                    onClick = { showTimeStep = true },
                    enabled = selectedDate != null,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.filter_next), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.cancel), fontSize = 18.sp)
                }
            }
        ) {
            DatePicker(
                state = datePickerState,
                title = {
                    Text(
                        text = stringResource(R.string.filter_date_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)
                    )
                }
            )
        }
    } else {
        val dateText = selectedDate
            ?.let { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(it) }
            .orEmpty()

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.filter_time_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // The date is repeated as text so a screen reader user always knows what they chose.
                    Text(
                        text = stringResource(R.string.filter_date_label, dateText),
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    if (useKeyboardTimeEntry) {
                        TimeInput(state = timePickerState)
                    } else {
                        TimePicker(state = timePickerState)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(
                        onClick = { useKeyboardTimeEntry = !useKeyboardTimeEntry },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = stringResource(
                                if (useKeyboardTimeEntry) R.string.time_use_dial else R.string.time_use_keyboard
                            ),
                            fontSize = 18.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        selectedDate?.let { date ->
                            val moment = LocalDateTime.of(
                                date,
                                LocalTime.of(timePickerState.hour, timePickerState.minute)
                            ).atZone(zone).toInstant().toEpochMilli()
                            onApply(moment)
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.filter_apply), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showTimeStep = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.filter_back), fontSize = 18.sp)
                }
            }
        )
    }
}
