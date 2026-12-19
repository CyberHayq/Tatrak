package am.cyberhayq.chat.ui.chat

import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.icu.text.TimeZoneNames
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.AlarmManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import eu.siacs.conversations.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * An open schedule picker for chat [chat]. [initial]: the instant it starts at. [uuid]: Change time for that row, with the
 * [state] and [reason] the user saw; null schedules the composer's [text], as it was when the picker opened.
 */
@Immutable
data class SchedulePick(
    val initial: Long,
    val chat: String,
    val uuid: String? = null,
    val state: Int = 0,
    val reason: Int = 0,
    val text: String? = null,
)

/** The picker's time rules (`knowledge/architecture/chat-screen.md`, Scheduled messages): Telegram's bounds, Signal's default and DST fixes. */
internal object ScheduleTime {
    const val MIN_AHEAD_MS = 60_000L
    const val MAX_DAYS = 365L

    /** The next full hour at least a minute away; after 23:00 that is tomorrow. */
    fun default(now: Long, zone: ZoneId): Long {
        val earliest = Instant.ofEpochMilli(now + MIN_AHEAD_MS).atZone(zone)
        val hour = earliest.truncatedTo(ChronoUnit.HOURS)
        return (if (hour == earliest) hour else hour.plusHours(1)).toInstant().toEpochMilli()
    }

    /** The DatePicker's value for [instant]'s local date: UTC midnight of that day. */
    fun dateMillis(instant: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(instant).atZone(zone).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    fun localTime(instant: Long, zone: ZoneId): LocalTime = Instant.ofEpochMilli(instant).atZone(zone).toLocalTime()

    private fun utcDate(dateMillis: Long): LocalDate = Instant.ofEpochMilli(dateMillis).atZone(ZoneOffset.UTC).toLocalDate()

    /** The picked day (UTC midnight) at local [hour]:[minute]: a time in a DST gap moves later, an ambiguous one takes the earlier offset. */
    fun resolve(dateMillis: Long, hour: Int, minute: Int, zone: ZoneId): Long =
        ZonedDateTime.of(utcDate(dateMillis), LocalTime.of(hour, minute), zone).toInstant().toEpochMilli()

    /** The same local time [MAX_DAYS] ahead, to the minute. */
    fun max(now: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(now).atZone(zone).plusDays(MAX_DAYS).truncatedTo(ChronoUnit.MINUTES).toInstant().toEpochMilli()

    /** Today to today + [MAX_DAYS] in [zone]. */
    fun selectable(dateMillis: Long, now: Long, zone: ZoneId): Boolean {
        val day = utcDate(dateMillis)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return !day.isBefore(today) && !day.isAfter(today.plusDays(MAX_DAYS))
    }

    /**
     * The due time for the choice, or null when it is less than a minute away. Change time confirmed without a change
     * keeps the stored instant, so an ambiguous hour or a changed offset never moves it (Signal #13232).
     */
    fun confirm(pick: SchedulePick, dateMillis: Long, hour: Int, minute: Int, now: Long, zone: ZoneId): Long? {
        val unchanged =
            pick.uuid != null && dateMillis == dateMillis(pick.initial, zone) &&
                localTime(pick.initial, zone).let { it.hour == hour && it.minute == minute }
        val due = if (unchanged) pick.initial else resolve(dateMillis, hour, minute, zone)
        if (due < now + MIN_AHEAD_MS) return null
        return minOf(due, max(now, zone))
    }

    /** "Yerevan", "GMT+4" for the picker's note. */
    fun zoneLabel(zone: ZoneId, at: Long, locale: Locale): Pair<String, String> {
        val city =
            runCatching { TimeZoneNames.getInstance(locale).getExemplarLocationName(zone.id) }.getOrNull()
                ?: zone.id.substringAfterLast('/').replace('_', ' ')
        val seconds = zone.rules.getOffset(Instant.ofEpochMilli(at)).totalSeconds
        val sign = if (seconds < 0) "-" else "+"
        val abs = Math.abs(seconds)
        val minutes = abs / 60 % 60
        val gmt = if (seconds == 0) "GMT" else "GMT$sign${abs / 3600}" + if (minutes == 0) "" else ":%02d".format(minutes)
        return city to gmt
    }
}

/** A Material3 date picker, then a time picker; [onConfirm] gets a due time within the bounds. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SchedulePicker(pick: SchedulePick, onConfirm: (Long) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val opened = remember { System.currentTimeMillis() }
    // the device's zone changed (in the settings, or a trip) while the picker was open: its times would be in the old one
    LifecycleResumeEffect(zone) {
        if (ZoneId.systemDefault() != zone) onDismiss()
        onPauseOrDispose {}
    }
    var timeStep by rememberSaveable(pick) { mutableStateOf(false) }
    val dates =
        rememberDatePickerState(
            initialSelectedDateMillis = ScheduleTime.dateMillis(pick.initial, zone),
            yearRange = LocalDate.now(zone).year..LocalDate.now(zone).plusDays(ScheduleTime.MAX_DAYS).year,
            selectableDates =
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long) = ScheduleTime.selectable(utcTimeMillis, System.currentTimeMillis(), zone)
                },
        )
    val start = ScheduleTime.localTime(pick.initial, zone)
    val time = rememberTimePickerState(start.hour, start.minute, DateFormat.is24HourFormat(context))
    var tooSoon by rememberSaveable(pick) { mutableStateOf(false) }
    if (!timeStep) {
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(onClick = { timeStep = true }, enabled = dates.selectedDateMillis != null) {
                    Text(stringResource(R.string.tatrak_scheduled_next))
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        ) {
            DatePicker(dates)
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tatrak_scheduled_pick_time)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TimePicker(time)
                if (tooSoon) {
                    Text(stringResource(R.string.tatrak_scheduled_too_soon), color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
                }
                // the offset of the picked time, not of today (summer and winter differ)
                ScheduleNotes(zone, dates.selectedDateMillis?.let { ScheduleTime.resolve(it, time.hour, time.minute, zone) } ?: opened)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val date = dates.selectedDateMillis ?: return@TextButton
                val due = ScheduleTime.confirm(pick, date, time.hour, time.minute, System.currentTimeMillis(), zone)
                if (due == null) tooSoon = true else onConfirm(due)
            }) {
                Text(stringResource(if (pick.uuid == null) R.string.tatrak_scheduled_schedule else R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = { timeStep = false }) { Text(stringResource(R.string.back)) } },
    )
}

/** The time zone, who sends it, and (each time the permission is missing) the exact-alarm note with its setting. */
@Composable
private fun ScheduleNotes(zone: ZoneId, at: Long) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val alarms = remember { context.getSystemService(AlarmManager::class.java) }
    var exact by remember { mutableStateOf(AlarmManagerCompat.canScheduleExactAlarms(alarms)) }
    // back from the system setting
    LifecycleResumeEffect(Unit) {
        exact = AlarmManagerCompat.canScheduleExactAlarms(alarms)
        onPauseOrDispose {}
    }
    val (city, gmt) = remember(zone, locale, at) { ScheduleTime.zoneLabel(zone, at, locale) }
    val note = MaterialTheme.colorScheme.onSurfaceVariant
    Text(stringResource(R.string.tatrak_scheduled_zone, city, gmt), color = note, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
    Text(stringResource(R.string.tatrak_scheduled_by_phone), color = note, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
    if (exact || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    Text(stringResource(R.string.tatrak_scheduled_may_be_late), color = note, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
    TextButton(onClick = {
        try {
            context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + context.packageName)))
        } catch (e: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
        }
    }) {
        Text(stringResource(R.string.tatrak_scheduled_allow_exact))
    }
}
