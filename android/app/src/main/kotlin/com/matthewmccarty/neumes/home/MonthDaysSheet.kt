package com.matthewmccarty.neumes.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.matthewmccarty.neumes.core.LiturgicalDay
import com.matthewmccarty.neumes.core.LocalDay
import com.matthewmccarty.neumes.core.ObservanceTitle
import com.matthewmccarty.neumes.design.HoursFonts
import com.matthewmccarty.neumes.design.LocalHoursPalette
import com.matthewmccarty.neumes.model.LocalAppModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * The month's Offices (`MonthOfficeDaysSheet`): each day with its weekday, its class and its title, today marked and
 * the day chosen in red. The arrows turn the month, and the calendar button chooses any date the edition serves.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthDaysSheet(onDismiss: () -> Unit) {
    val model = LocalAppModel.current
    val repository = model.repository ?: return
    val selected = model.selectedDay?.date ?: LocalDay.currentOfficeDay()
    var month by remember { mutableStateOf(YearMonth.of(selected.year, selected.month)) }
    var showsDatePicker by remember { mutableStateOf(false) }
    val coverage = repository.coverage
    val firstMonth = YearMonth.of(coverage.start.year, coverage.start.month)
    val lastMonth = YearMonth.of(coverage.endInclusive.year, coverage.endInclusive.month)
    val days by produceState(emptyList<LiturgicalDay>(), month, repository) {
        value = withContext(Dispatchers.IO) {
            repository.days(LocalDay(month.year, month.monthValue, 1)..LocalDay(month.year, month.monthValue, month.lengthOfMonth()))
        }
    }
    val today = LocalDay.currentOfficeDay()
    val listState = rememberLazyListState()
    LaunchedEffect(days) {
        val index = days.indexOfFirst { it.date == selected }.takeIf { it >= 0 } ?: days.indexOfFirst { it.date == today }
        if (index > 2) listState.scrollToItem(index - 2)
    }

    fun choose(day: LocalDay) {
        model.select(day)
        onDismiss()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { showsDatePicker = true }) {
                Icon(Icons.Outlined.DateRange, contentDescription = "Choose a date")
            }
            Text(
                month.format(DateTimeFormatter.ofPattern("LLLL yyyy")),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).padding(start = 4.dp),
            )
            IconButton(onClick = { month = month.minusMonths(1) }, enabled = month > firstMonth) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
            }
            IconButton(onClick = { month = month.plusMonths(1) }, enabled = month < lastMonth) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
            }
        }
        HorizontalDivider()
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
            items(days, key = { it.date.toString() }) { day ->
                DayRow(day, isSelected = day.date == selected, isToday = day.date == today) { choose(day.date) }
            }
        }
    }

    if (showsDatePicker) {
        val start = coverage.start.toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        val end = coverage.endInclusive.toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = selected.toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
            yearRange = coverage.start.year..coverage.endInclusive.year,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis in start..end
            },
        )
        DatePickerDialog(
            onDismissRequest = { showsDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    showsDatePicker = false
                    state.selectedDateMillis?.let {
                        choose(LocalDay.of(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()))
                    }
                }) { Text("Go") }
            },
            dismissButton = {
                TextButton(onClick = { showsDatePicker = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state)
        }
    }
}

@Composable
private fun DayRow(day: LiturgicalDay, isSelected: Boolean, isToday: Boolean, onClick: () -> Unit) {
    val palette = LocalHoursPalette.current
    val date: LocalDate = day.date.toLocalDate()
    val markerColor = when {
        isToday -> MaterialTheme.colorScheme.onPrimary
        isSelected -> palette.todayAccent
        else -> palette.secondaryInk
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onClick)
            .semantics {
                role = Role.Button
                selected = isSelected
                contentDescription = listOfNotNull(
                    date.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")),
                    day.rankLabel,
                    ObservanceTitle.latin(day.titleLatin),
                    if (isToday) "Today" else null,
                ).joinToString(", ")
            }
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            Modifier
                .size(48.dp)
                .then(if (isToday) Modifier.background(palette.todayAccent, RoundedCornerShape(12.dp)) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall,
                    color = markerColor,
                )
                Text(
                    "${day.date.day}",
                    style = MaterialTheme.typography.titleLarge,
                    color = if (isToday) MaterialTheme.colorScheme.onPrimary else if (isSelected) palette.todayAccent else palette.ink,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            day.rankLabel?.let {
                Text(it, style = HoursFonts.garamond(15.sp), color = if (isSelected) palette.todayAccent else palette.secondaryInk)
            }
            Text(ObservanceTitle.latin(day.titleLatin), style = HoursFonts.garamond(20.sp, lineHeight = 24.sp), color = palette.ink)
        }
    }
}
